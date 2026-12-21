<!--
文件用途：为织云 ERP 页面提供可复用的TopBar展示或交互能力。
文件版本：1.1.0
功能目的：为织云 ERP 页面提供可复用的TopBar展示或交互能力。
设计思路：以属性接收调用页面提供的数据和配置，以事件返回用户操作；组件不决定业务授权。
实现方法：封装稳定视觉结构与通用交互，由业务页面传入数据并处理事件。
关键约束：不能绕过调用页或服务端的数据权限。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，识别自主订单审批抄送并展示快照。
修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为
最近测试时间：2026-12-18；测试人员：待确认；测试状态：构建通过，通知抄送详情待单独实测
测试范围与记录位置：见自主订单任务记录。
-->
<script setup lang="ts">
/**
 * 顶栏公共组件：公司名logo + 全局搜索(a-auto-complete) + 通知铃铛(a-badge+a-dropdown) + 当前登录人(用户菜单)
 * 被 Workbench / Home 复用。搜索命中"功能/人员/单据"跳转。
 * 业务逻辑与接口调用保持不变，仅 UI 控件换成 ant-design-vue。
 */
import { resetPerms } from '../utils/perms'
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import message from 'ant-design-vue/es/message'
import { BellOutlined, LogoutOutlined, SettingOutlined, LockOutlined, UserOutlined, AppstoreOutlined } from '@ant-design/icons-vue'
import { useTabsStore } from '../store/tabs'
import api from '../api'
import { MODULE_FUNCTIONS } from '../config/modules'
import { approvalBusinessName, documentBusinessType } from '../utils/approvalBusiness'
import OrderAdjustmentApprovalSummary from './OrderAdjustmentApprovalSummary.vue'
import SelfOrderApprovalSummary from './SelfOrderApprovalSummary.vue'

const emit = defineEmits<{ (e: 'search', keyword: string): void }>()
const router = useRouter()

const companyName = ref('')
const logoUrl = ref('')
const userName = ref('')       // 真实登录人 nick_name
const userNo = ref('')         // 真实登录人工号 user_name
const firstChar = ref('织')

// 通知
const messages = ref<any[]>([])
const unread = ref(0)
const showMsg = ref(false)
const copiedOrder = ref<any>()
const selectedNotice = ref<any>()

// 搜索（a-auto-complete：v-model:value + :options + @select）
const keyword = ref('')
const suggestions = ref<any[]>([])

// 用户菜单（当前登录人 + 退出）
const userMenuOpen = ref(false)

let msgTimer: any = null

onMounted(async () => {
  await Promise.all([loadCompany(), loadUser(), loadUnread()])
  msgTimer = setInterval(loadUnread, 60000) // 每分钟刷未读
})

onBeforeUnmount(() => { if (msgTimer) clearInterval(msgTimer) })

async function loadCompany() {
  try {
    const res: any = await api.get('/public/company')
    if (res.code === 200 && res.data) {
      companyName.value = res.data.company_name || ''
      logoUrl.value = res.data.logo_url || ''
    }
  } catch { companyName.value = '织云ERP' }
}

async function loadUser() {
  try {
    const res: any = await api.get('/system/profile/info')
    if (res.code === 200 && res.data) {
      userName.value = res.data.nick_name || res.data.user_name || ''
      userNo.value = res.data.user_name || ''
      firstChar.value = (userName.value || '织').slice(0, 1)
      // 缓存当前登录人 userId（DataTable 等按用户持久化配置用）——必须保留
      if (res.data.user_id != null) localStorage.setItem('userId', String(res.data.user_id))
    }
  } catch { /* ignore */ }
}

async function loadUnread() {
  try {
    const res: any = await api.get('/system/profile/messages/unread')
    if (res.code === 200) unread.value = res.data || 0
  } catch { /* ignore */ }
}

// 打开通知面板：拉取消息列表（下拉 open 变化触发，逻辑与原 toggleMsg 一致）
async function onMsgOpenChange(open: boolean) {
  showMsg.value = open
  if (open) {
    try {
      const res: any = await api.get('/system/profile/messages')
      if (res.code === 200) messages.value = res.data || []
    } catch { messages.value = [] }
  }
}

/** 一键已读不影响待办状态。 / Mark notifications as read without completing tasks. */
async function markAllMessagesRead() {
  try {
    const res: any = await api.post('/system/profile/messages/read-all')
    if (res.code !== 200) throw new Error(res.msg || '操作失败')
    messages.value.forEach(item => { item.read_flag = '1' })
    await loadUnread()
  } catch (error: any) { message.error(error?.response?.data?.msg || error?.message || '标记已读失败') }
}

/** 已读状态只属于当前接收人；接口会再次检查消息接收范围。 */
async function markMessageRead(item: any) {
  if (item.read_flag === '1') return
  try {
    const res: any = await api.post(`/system/profile/messages/${item.message_id}/read`)
    if (res.code !== 200) throw new Error(res.msg || '操作失败')
    item.read_flag = '1'
    await loadUnread()
  } catch (error: any) { message.error(error?.response?.data?.msg || error?.message || '标记已读失败') }
}
async function openMessage(item:any) {
  await markMessageRead(item)
  const path=String(item.path || '')
  const noticeMatch = path.match(/^\/system\/notice\?noticeId=(\d+)$/)
  if (noticeMatch && item.category === 'notice') {
    // 公告正文来自当前用户已收到的消息快照，不依赖公告管理权限，也不通过编号读取任意公告。
    selectedNotice.value = {
      title: item.message || '通知公告',
      content: item.notice_content || '',
      createTime: item.create_time || '',
    }
    showMsg.value = false
    return
  }
  const copyMatch = path.match(/^\/approve\/copy\?taskId=(\d+)$/)
  if (copyMatch) {
    try { const result:any = await api.get('/approval/customer-orders/copies/' + copyMatch[1]); if (result.code !== 200) throw Error(result.msg); copiedOrder.value=result.data; showMsg.value=false }
    catch (error:any) { message.error(error?.response?.data?.msg || error.message || '抄送记录不可用') }
    return
  }
  const target = /^\/approve\/(waiting\?taskId|initiated\?instanceId)=\d+$/.test(path) ? path : path === '/task/taskWaiting' ? '/approve/waiting' : path === '/task/myDocument' ? '/approve/initiated' : ''
  if (target) { showMsg.value=false; await router.push(target) }
}

// 全局搜索：输入≥1字节触发（后端支持中文），命中跳转
// 全局搜索：合并「功能(本地匹配目录) + 人员(后端)」，单据待业务模块开发后接入
async function onSearch(v: string) {
  const kw = (v ?? '').trim()
  if (!kw) { suggestions.value = []; return }
  emit('search', kw)

  // 1) 功能：本地匹配功能目录（标题/模块含关键词）
  const funcHits = MODULE_FUNCTIONS
    .filter(f => f.title.includes(kw) || f.module.includes(kw))
    .map(f => ({ type: 'function', key: f.key, title: f.title, route: f.route, module: f.module, value: f.title }))

  // 2) 人员：后端搜姓名/工号/手机号
  let personHits: any[] = []
  try {
    const res: any = await api.get('/system/profile/search', { params: { keyword: kw } })
    if (res.code === 200) {
      personHits = (res.data || []).map((p: any) => ({
        type: 'person', key: 'p' + p.user_id, title: p.nick_name,
        userName: p.user_name, phone: p.phone, value: `${p.nick_name}(${p.user_name})`,
      }))
    }
  } catch { personHits = [] }

  suggestions.value = [...funcHits, ...personHits]
}

// 兼容 AutoComplete @select 的两种签名：只带 value（字符串），或带 value+option（对象）
function pickSug(vOrS: any, opt?: any) {
  const s: any = opt && typeof opt === 'object' ? opt : vOrS
  if (!s || typeof s !== 'object') { keyword.value = ''; return }
  keyword.value = ''
  if (s.type === 'function') {
    // 命中功能 → 跳转该功能路由
    try { router.push({ name: s.route }) } catch { message.info(`功能「${s.title}」页面开发中`) }
  } else if (s.type === 'person') {
    // 命中人员 → 跳人员信息列表，并带 keyword（用工号精确定位到该人）
    try { router.push({ name: 'Person', query: { keyword: s.userName || s.title } }) } catch { /* ignore */ }
  }
}

function onUserMenuClick({ key }: { key: string | number }) {
  if (key === 'profile') {
    userMenuOpen.value = false
    openProfile()
  } else if (key === 'password') {
    userMenuOpen.value = false
    openPassword()
  } else if (key === 'logout') {
    userMenuOpen.value = false
    logout()
  }
}

async function logout() {
  try { await api.post('/auth/logout') } catch { /* 本地会话仍需清理 */ }
  useTabsStore().clearSession()
  sessionStorage.removeItem('token')
  sessionStorage.removeItem('userId')
  resetPerms()   // 换账号前清内存权限，防残留上一账号的可见性
  localStorage.removeItem('token')
  localStorage.removeItem('userId')
  router.push({ name: 'Login' })
}

// ===== 个人中心：修改资料 / 修改密码 =====
const profileOpen = ref(false)
const profileSaving = ref(false)
const profileForm = ref({ nickName: '', phoneNumber: '', email: '' })
const pwdOpen = ref(false)
const pwdSaving = ref(false)
const pwdForm = ref({ oldPassword: '', newPassword: '', confirm: '' })

async function openProfile() {
  profileForm.value = { nickName: userName.value, phoneNumber: '', email: '' }
  try {
    const res: any = await api.get('/system/profile/info')
    if (res.code === 200 && res.data) {
      profileForm.value = {
        nickName: res.data.nick_name || '',
        phoneNumber: res.data.phone_number || '',
        email: res.data.email || '',
      }
    }
  } catch { /* ignore */ }
  profileOpen.value = true
}

async function saveProfile() {
  if (!profileForm.value.nickName.trim()) { message.warning('昵称不能为空'); return }
  profileSaving.value = true
  try {
    const res: any = await api.put('/system/profile', {
      nickName: profileForm.value.nickName.trim(),
      phoneNumber: profileForm.value.phoneNumber.trim(),
      email: profileForm.value.email.trim(),
    })
    if (res.code === 200) {
      message.success('资料已更新')
      profileOpen.value = false
      await loadUser()  // 刷新右上角昵称
    } else message.error(res.msg || '保存失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '保存失败') }
  finally { profileSaving.value = false }
}

function openPassword() {
  pwdForm.value = { oldPassword: '', newPassword: '', confirm: '' }
  pwdOpen.value = true
}

async function savePassword() {
  const { oldPassword, newPassword, confirm } = pwdForm.value
  if (!oldPassword) { message.warning('请输入原密码'); return }
  if (!newPassword || newPassword.length < 6) { message.warning('新密码至少 6 位'); return }
  if (newPassword !== confirm) { message.warning('两次输入的新密码不一致'); return }
  pwdSaving.value = true
  try {
    const res: any = await api.put('/system/profile/password', { oldPassword, newPassword })
    if (res.code === 200) {
      message.success('密码修改成功，下次登录用新密码')
      pwdOpen.value = false
    } else message.error(res.msg || '修改失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '修改失败') }
  finally { pwdSaving.value = false }
}
</script>

<template>
  <header class="topbar">
    <div class="company">
      <div class="clogo">
        <img v-if="logoUrl" :src="logoUrl" :alt="companyName" />
        <div v-else class="clogo-ph">织</div>
      </div>
      <span class="cname">{{ companyName || '织云 ERP' }}</span>
    </div>

    <!-- 全局搜索：a-auto-complete（命中功能/人员/单据跳转） -->
    <div class="top-search">
      <a-auto-complete
        v-model:value="keyword"
        :options="suggestions"
        allow-clear
        placeholder="搜索功能 / 人员 / 单据... 如：公司档案、张丽、13800138000"
        @search="onSearch"
        @select="pickSug"
      >
        <!-- 自定义下拉项：图标 + 名称 + 副标题（人员显示工号，其余显示电话等） -->
        <template #option="s">
          <div class="sug-item">
            <!-- 功能：antd 功能图标；人员：用户图标 -->
            <AppstoreOutlined v-if="s.type === 'function'" class="sug-ico-fn" />
            <UserOutlined v-else class="sug-ico-user" />
            <span class="sug-name">{{ s.title }}</span>
            <span class="sug-sub">{{ s.type === 'person' ? '工号 ' + s.userName : '功能' }}</span>
          </div>
        </template>
      </a-auto-complete>
    </div>

    <div class="tools">
      <a-modal :open="!!selectedNotice" :title="selectedNotice?.title || '通知公告'" :width="760" :footer="null" @cancel="selectedNotice=undefined">
        <div class="notice-meta">发布时间：{{ (selectedNotice?.createTime || '').slice(0, 16) || '—' }}</div>
        <div class="notice-content">{{ selectedNotice?.content || '本条通知未附带正文。' }}</div>
      </a-modal>
      <a-modal :open="!!copiedOrder" :title="`抄送的${approvalBusinessName(copiedOrder?.businessType) || '客户订单'}`" :width="800" :footer="null" @cancel="copiedOrder=undefined">
        <OrderAdjustmentApprovalSummary v-if="documentBusinessType(copiedOrder?.businessType) === 'order_adjustment'" :order="copiedOrder" />
        <SelfOrderApprovalSummary v-else-if="documentBusinessType(copiedOrder?.businessType) === 'self_order'" :order="copiedOrder" />
        <a-descriptions v-else-if="copiedOrder" bordered size="small" :column="2"><a-descriptions-item label="订单编号">{{ copiedOrder.orderNo }}</a-descriptions-item><a-descriptions-item label="客户">{{ copiedOrder.document?.customerName || '—' }}</a-descriptions-item><a-descriptions-item label="公司">{{ copiedOrder.document?.companyName || '—' }}</a-descriptions-item><a-descriptions-item label="订单日期">{{ copiedOrder.document?.date || '—' }}</a-descriptions-item></a-descriptions>
        <h4 style="margin-top:20px">审批记录</h4><a-timeline><a-timeline-item v-for="(item,index) in copiedOrder?.history || []" :key="index"><strong>{{ item.nodeName }}</strong> · {{ item.approver || '系统' }} · {{ item.action === 'PASS' ? '通过' : item.action === 'REJECT' ? '退回' : '记录' }}<div>{{ item.message || '' }}</div><small>{{ item.updateTime || '' }}</small></a-timeline-item></a-timeline>
      </a-modal>
      <!-- 通知铃铛：a-badge 未读角标 + a-dropdown 下拉面板 -->
      <a-dropdown :trigger="['click']" placement="bottomRight" @open-change="onMsgOpenChange">
        <a-badge :count="unread" :overflow-count="99" class="bell-badge">
          <a-button type="text" class="bell-btn">
            <bell-outlined />
          </a-button>
        </a-badge>
        <template #overlay>
          <div class="msg-panel">
            <div class="msg-title">通知 <span v-if="unread > 0" class="msg-unread">{{ unread }} 条未读</span><a v-if="unread > 0" style="float:right" @click.stop="markAllMessagesRead">全部标记已读</a></div>
            <div v-if="messages.length === 0" class="msg-empty">暂无通知</div>
            <div v-for="m in messages" :key="m.message_id" class="msg-item" :class="{ unread: m.read_flag === '0' }">
              <div class="msg-item-title">{{ m.title || '（无标题）' }}</div>
              <div class="msg-item-body">{{ m.message || '' }}</div>
              <div class="msg-item-time">{{ (m.create_time || '').slice(0, 16) }} <a v-if="m.path && m.category === 'notice' && /^\/system\/notice\?noticeId=\d+$/.test(m.path)" @click.stop="openMessage(m)">查看公告</a> <a v-if="m.path && (/^\/approve\/(waiting\?taskId|initiated\?instanceId|copy\?taskId)=\d+$/.test(m.path) || ['/task/taskWaiting','/task/myDocument'].includes(m.path))" @click.stop="openMessage(m)">查看审批</a> <a v-if="m.read_flag === '0'" @click.stop="markMessageRead(m)">标记已读</a></div>
            </div>
          </div>
        </template>
      </a-dropdown>

      <!-- 当前登录人：a-dropdown 用户菜单（头像+昵称，下拉含"退出"） -->
      <a-dropdown v-model:open="userMenuOpen" :trigger="['click']" placement="bottomRight">
        <span class="user">
          <a-avatar :size="30" class="avatar">{{ firstChar }}</a-avatar>
          <span class="uname">{{ userName || '...' }}</span>
        </span>
        <template #overlay>
          <a-menu @click="onUserMenuClick">
            <a-menu-item key="info" disabled>
              <span class="menu-info">{{ userName }}<span v-if="userNo" class="menu-sub">工号 {{ userNo }}</span></span>
            </a-menu-item>
            <a-menu-divider />
            <a-menu-item key="profile">
              <setting-outlined /> 个人资料
            </a-menu-item>
            <a-menu-item key="password">
              <lock-outlined /> 修改密码
            </a-menu-item>
            <a-menu-divider />
            <a-menu-item key="logout">
              <logout-outlined /> 退出登录
            </a-menu-item>
          </a-menu>
        </template>
      </a-dropdown>
    </div>

    <!-- 个人资料 -->
    <a-modal v-model:open="profileOpen" title="个人资料" width="420px" ok-text="保存" cancel-text="取消"
      :confirm-loading="profileSaving" @ok="saveProfile">
      <a-form layout="vertical">
        <a-form-item label="昵称">
          <a-input v-model:value="profileForm.nickName" placeholder="显示名称" allow-clear />
        </a-form-item>
        <a-form-item label="手机号">
          <a-input v-model:value="profileForm.phoneNumber" :maxlength="11" placeholder="11 位手机号" allow-clear />
        </a-form-item>
        <a-form-item label="邮箱">
          <a-input v-model:value="profileForm.email" placeholder="选填" allow-clear />
        </a-form-item>
        <div class="tip">工号（登录用户名）不可修改；如需改工号请联系管理员。</div>
      </a-form>
    </a-modal>

    <!-- 修改密码 -->
    <a-modal v-model:open="pwdOpen" title="修改密码" width="400px" ok-text="确认修改" cancel-text="取消"
      :confirm-loading="pwdSaving" @ok="savePassword">
      <a-form layout="vertical">
        <a-form-item label="原密码">
          <a-input-password v-model:value="pwdForm.oldPassword" placeholder="请输入当前密码" autocomplete="current-password" />
        </a-form-item>
        <a-form-item label="新密码">
          <a-input-password v-model:value="pwdForm.newPassword" placeholder="至少 6 位" autocomplete="new-password" />
        </a-form-item>
        <a-form-item label="确认新密码">
          <a-input-password v-model:value="pwdForm.confirm" placeholder="再输一遍新密码" autocomplete="new-password" />
        </a-form-item>
      </a-form>
    </a-modal>
  </header>
</template>

<style scoped>
.topbar {
  height: 56px; background: #fff; border-bottom: 1px solid #E5E8EF;
  display: flex; align-items: center; padding: 0 20px; gap: 16px; flex-shrink: 0;
  position: relative; z-index: 20;
}
.company { display: flex; align-items: center; gap: 8px; flex-shrink: 0; }
.clogo { width: 26px; height: 26px; border-radius: 6px; background: #1E5EFF; display: flex; align-items: center; justify-content: center; overflow: hidden; }
.clogo img { width: 100%; height: 100%; object-fit: contain; }
.clogo-ph { color: #fff; font-weight: 700; font-size: 13px; }
.cname { font-size: 16px; font-weight: 600; color: #1D2129; }

.top-search { flex: 1 1 auto; min-width: 0; max-width: 520px; margin: 0 18px; }
/* auto-complete 内部 select 撑满父容器（否则会缩成窄条） */
.top-search :deep(.ant-select) { width: 100% !important; min-width: 0; }
.top-search :deep(.ant-select-selector) { border-radius: 8px !important; }
.shortcut { background: #F0F2F5; color: #86909C; font-size: 11px; padding: 2px 8px; border-radius: 4px; margin-left: 4px; }
/* 自定义下拉建议项（覆盖 antd 默认 option 样式） */
.sug-item { display: flex; align-items: center; gap: 8px; padding: 8px 12px; font-size: 13px; }
.sug-ico-fn { color: #1E5EFF; font-size: 15px; }
.sug-ico-user { color: #00B388; font-size: 15px; }
.sug-name { color: #1D2129; }
.sug-sub { color: #86909C; font-size: 12px; margin-left: auto; }

.tools { margin-left: auto; display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.bell-badge { display: flex; align-items: center; }
.bell-btn { display: flex; align-items: center; font-size: 18px; color: #4E5969; }
.msg-panel { width: 320px; max-height: 380px; overflow: auto; background: #fff; border: 1px solid #E5E8EF; border-radius: 8px; box-shadow: 0 8px 24px rgba(29,33,41,.12); }
.msg-title { padding: 10px 12px; font-weight: 600; font-size: 14px; border-bottom: 1px solid #F0F2F5; color: #1D2129; }
.msg-unread { font-size: 12px; color: #F53F3F; font-weight: 400; margin-left: 6px; }
.msg-empty { padding: 24px; text-align: center; color: #86909C; font-size: 13px; }
.msg-item { padding: 10px 12px; border-bottom: 1px solid #F7F8FA; }
.msg-item.unread { background: #F5F8FF; }
.msg-item-title { font-size: 13px; font-weight: 600; color: #1D2129; margin-bottom: 2px; }
.msg-item-body { font-size: 12px; color: #4E5969; margin-bottom: 2px; }
.msg-item-time { font-size: 11px; color: #C9CDD4; }
.notice-meta { margin-bottom: 12px; color: #86909C; font-size: 12px; }
.notice-content { max-height: 55vh; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; color: #1D2129; line-height: 1.75; }

.user { display: flex; align-items: center; gap: 8px; cursor: pointer; }
.avatar { background: #1E5EFF; color: #fff; font-size: 13px; font-weight: 600; }
.uname { font-size: 14px; color: #1D2129; }
.menu-info { display: flex; flex-direction: column; }
.menu-sub { font-size: 12px; color: #86909C; }
.tip { font-size: 12px; color: #86909C; line-height: 1.5; }
</style>
