/*
 * 文件版本：1.0.0
 * 文件用途：读写当前浏览器的异常恢复副本。
 * 功能目的：每位用户每个功能保留一份新增内容，已有单据按稳定标识分别覆盖。
 * 设计思路：IndexedDB 事务完成后才算备份成功。关闭页面时以同步暂存补足异步写入窗口。
 * 实现方法：同源隔离、用户与功能联合索引、单据主键覆盖、按时间索引清理过期记录。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：浏览器 IndexedDB、Web Storage、frontend/src/composables/useDocumentBackup.ts。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：读写当前浏览器的异常恢复副本。
// 文件版本：1.0.0
// 功能目的：每位用户每个功能保留一份新增内容，已有单据按稳定标识分别覆盖。
// 设计思路：IndexedDB 事务完成后才算备份成功。关闭页面时以同步暂存补足异步写入窗口。
// 实现方法：同源隔离、用户与功能联合索引、单据主键覆盖、按时间索引清理过期记录。
// 依赖与引用：浏览器 IndexedDB、Web Storage、frontend/src/composables/useDocumentBackup.ts。
// 初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
// 测试：2026-12-15，Codex，范围及结果见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
export interface BackupRecord {
  key: string
  scope: string
  id: string
  version: number
  time: number
  summary: string
  payload: string
}

const retention = 30 * 86400000
const emergency = 'zy:backup:pending:'
let connection: Promise<IDBDatabase> | undefined

function database() {
  if (!connection) {
    connection = new Promise<IDBDatabase>((resolve, reject) => {
      const request = indexedDB.open('zy-document-backups', 1)
      request.onupgradeneeded = () => {
        const store = request.result.createObjectStore('copies', { keyPath: 'key' })
        store.createIndex('scope', 'scope')
        store.createIndex('time', 'time')
      }
      request.onsuccess = () => {
        const db = request.result
        db.onversionchange = () => { db.close(); connection = undefined }
        db.onclose = () => { connection = undefined }
        resolve(db)
      }
      request.onerror = () => reject(request.error)
    })
    connection.catch(() => { connection = undefined })
  }
  return connection
}

// 使用事务完成事件，避免 put 成功后因配额限制回滚却仍显示已备份。
async function transact(run: (store: IDBObjectStore) => void) {
  const db = await database()
  return new Promise<void>((resolve, reject) => {
    const tx = db.transaction('copies', 'readwrite')
    tx.oncomplete = () => resolve()
    tx.onabort = () => reject(tx.error)
    run(tx.objectStore('copies'))
  })
}

export function stageBackup(row: BackupRecord) {
  // 页面卸载不会等待异步事务。仅暂存还没提交的最后一次输入，下次打开时归并。
  localStorage.setItem(emergency + row.key, JSON.stringify(row))
}

export async function putBackup(row: BackupRecord) {
  await transact(store => store.put(row))
  const raw = localStorage.getItem(emergency + row.key)
  if (raw && JSON.parse(raw).time <= row.time) localStorage.removeItem(emergency + row.key)
}

export async function removeBackup(key: string) {
  localStorage.removeItem(emergency + key)
  await transact(store => store.delete(key))
}

export async function listBackups(scope: string) {
  const cutoff = Date.now() - retention
  const rows = new Map<string, BackupRecord>()
  await transact(store => {
    // 清理所有过期记录。通过索引游标删除，无需读取其他用户的表单正文。
    const stale = store.index('time').openKeyCursor(IDBKeyRange.upperBound(cutoff))
    stale.onsuccess = () => {
      const cursor = stale.result
      if (cursor) { store.delete(cursor.primaryKey); cursor.continue() }
    }
    const request = store.index('scope').getAll(scope)
    request.onsuccess = () => {
      for (const row of request.result as BackupRecord[]) {
        if (row.time > cutoff && row.key === scope + ':' + row.id) rows.set(row.key, row)
      }
    }
  })
  // 多个浏览器页可能先后退出，只采用时间更新且属于当前用户、当前功能的副本。
  for (const key of Object.keys(localStorage)) {
    if (!key.startsWith(emergency + scope + ':')) continue
    const raw = localStorage.getItem(key)
    if (!raw) continue
    const row: BackupRecord = JSON.parse(raw)
    if (row.scope !== scope || row.key !== scope + ':' + row.id || key !== emergency + row.key) continue
    if (row.time > cutoff && row.time > (rows.get(row.key)?.time ?? 0)) {
      await putBackup(row)
      rows.set(row.key, row)
    } else localStorage.removeItem(key)
  }
  return [...rows.values()].sort((a,b) => b.time - a.time)
}
