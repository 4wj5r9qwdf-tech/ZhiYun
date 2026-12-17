/**
 * 文件用途：共享款式裁剪构成的数据类型及裁片包默认命名规则。
 * 功能目的：编辑器和工艺方案查阅同一构成时显示一致。
 * 设计思路：保留原单据的类型、部件和裁片关系，默认名称仅用于展示。
 * 实现方法：复用原有类型定义及按部件编号的命名函数。
 * 依赖与引用：StyleCutStructureManage.vue、StyleCutOverview.vue、款式工艺方案功能任务。
 * 维护责任：JY，Codex 辅助，2026-12-15。测试见款式工艺方案功能任务。
 */
export type StyleOption = { id: string; styleCode: string; styleName: string; categoryId: string; categoryName?: string; customerName?: string; configured?: boolean; documentCode?: string; documentStatus?: string; documentRevision?: string }
export type PieceRow = { id?: string; localKey?: string; pieceId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; quantity: number; sortOrder: number }
export type BundleRow = { id?: string; localKey?: string; name: string; sortOrder: number; pieces: PieceRow[] }
export type CutTypeRow = { id?: string; localKey?: string; cutTypeId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; sortOrder: number; bundles: BundleRow[] }
export type PartRow = { id?: string; localKey?: string; componentId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; sortOrder: number; cutTypes: CutTypeRow[] }
export type Structure = { style: StyleOption; revision: string; parts: PartRow[]; remark?: string; documentCode?: string; documentStatus?: string }

/** 默认包名随当前部件及包顺序显示；留空的包名仍按空值保存。 */
export function defaultPackageName(partName: string | undefined, packageNumber: number) {
  return `${partName?.trim() || ''}裁片包${packageNumber}`
}
