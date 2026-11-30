<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowRight, RefreshCw } from 'lucide-vue-next'
import {
  adminHas, adminSession, canOpenAdmin, readAppointmentOperations, readDocuments, readKnowledgeLibrary,
  readModelCallAttempts, readModelCallOverview, readPendingArrangements,
} from '../api/admin'
import { clock, observedModelLabel, reasons } from './agentTraceLabels'
import { hospitalDay } from './hospitalCalendar'
import { useKnowledgeRead } from './useKnowledgeRead'

const today = ref(hospitalDay())
const dates = computed(() => ({ from: today.value, to: today.value }))
const showOverview = adminHas('SUPER_ADMIN')
const showKnowledge = canOpenAdmin('admin-knowledge')
const showPending = adminHas('SCHEDULER')
const pending = useKnowledgeRead(signal => showPending ? readPendingArrangements(signal) : Promise.resolve(undefined))
const visits = useKnowledgeRead(signal => showOverview ? readAppointmentOperations(dates.value, signal) : Promise.resolve(undefined))
const knowledge = useKnowledgeRead(async signal => {
  if (!showKnowledge) return undefined
  const [documents, groups] = await Promise.all([readDocuments(signal), readKnowledgeLibrary(signal)])
  return {
    drafts: documents.filter(row => row.draftVersion != null).length,
    failed: groups.reduce((total, group) => total + group.failed, 0),
  }
})
const calls = useKnowledgeRead(async signal => {
  if (!showOverview) return undefined
  const range = dates.value
  const overview = await readModelCallOverview(range, signal)
  const failed = overview.totals.failed
  if (!failed) return { failed, latest: undefined, model: undefined }
  const { items } = await readModelCallAttempts({ ...range, outcome: 'FAILED' }, signal)
  const latest = items[0]
  return { failed, latest, model: overview.options.find(option => option.key === latest?.modelKey) }
})
const shortcuts = [
  ['admin-schedules', '查看负责科室排班'], ['admin-today-triage', '查看今日分诊'],
  ['admin-appointments', '核对预约和签到'], ['admin-visit-review', '复核就诊结果'],
  ['admin-staff', '管理岗位账号'], ['admin-setup', '准备业务数据与预约开放'],
].filter(([name]) => canOpenAdmin(name))

const sections = [pending, knowledge, visits, calls]
const running = computed(() => sections.some(section => section.state.value === 'loading'))
const expired = computed(() => sections.some(section => section.state.value === 'session'))
const counts = computed(() => visits.data.value ? [
  { label: '开放排班', value: visits.data.value.openSchedules, unit: '场', to: { name: 'admin-schedules', query: { ...dates.value, status: 'OPEN' } } },
  { label: '有效预约', value: visits.data.value.totals.booked, unit: '笔', to: { name: 'admin-visit-operations', query: dates.value } },
  { label: '可预约余号', value: visits.data.value.totals.remaining, unit: '个', to: { name: 'admin-visit-operations', query: dates.value } },
] : [])
const number = new Intl.NumberFormat('zh-CN')

function refresh() {
  today.value = hospitalDay()
  sections.forEach(section => section.reload())
}
</script>

<template>
  <header class="admin-list-heading workbench-heading">
    <div>
      <h1 class="admin-page-title">欢迎，{{ adminSession?.displayName }}</h1>
      <p class="admin-muted">工作台 · <time :datetime="today">{{ today }}</time>（北京时间）</p>
    </div>
    <button class="admin-button" type="button" :disabled="running" @click="refresh"><RefreshCw :size="16" aria-hidden="true" /> 刷新</button>
  </header>

  <p v-if="expired" class="admin-form-error" role="alert">
    管理员会话已失效。<RouterLink class="admin-text-link" :to="{ name: 'admin-login' }">重新登录</RouterLink>
  </p>
  <p v-if="$route.query.denied" class="admin-form-error" role="alert">当前岗位没有访问该页面的权限。</p>
  <section v-if="adminSession?.bookingPending && canOpenAdmin('admin-setup')" class="admin-panel workbench-pending" aria-labelledby="workbench-booking-setup">
    <header class="admin-panel-toolbar"><h2 id="workbench-booking-setup">医院配置已完成，预约待开放</h2></header>
    <div class="catalog-editor">
      <p>准备科室、医生和排班后，检查查号范围，再开放患者预约。</p>
      <RouterLink class="admin-button admin-button--primary" :to="{ name: 'admin-setup' }">准备业务数据</RouterLink>
    </div>
  </section>
  <section v-if="showPending" class="admin-panel workbench-pending" aria-labelledby="workbench-pending">
    <header class="admin-panel-toolbar"><h2 id="workbench-pending">停诊待办</h2></header>
    <p v-if="pending.state.value === 'loading'" class="admin-empty" role="status">正在读取停诊待办…</p>
    <div v-else-if="pending.state.value === 'error'" class="admin-empty" role="alert">
      停诊待办加载失败。<button class="admin-button" type="button" @click="pending.reload">重试停诊待办</button>
    </div>
    <div v-else-if="pending.data.value" class="workbench-queue">
      <RouterLink :to="{ name: 'admin-appointments', query: { status: 'INTERRUPTED', pendingArrangement: 'true' } }">
        <strong>待安排的停诊预约</strong>
        <span class="workbench-value">{{ number.format(pending.data.value.count) }} <small>笔</small></span>
        <ArrowRight :size="17" aria-hidden="true" />
      </RouterLink>
    </div>
  </section>
  <section v-if="!adminHas('SUPER_ADMIN') && shortcuts.length" class="admin-panel" aria-labelledby="workbench-shortcuts">
    <header class="admin-panel-toolbar"><h2 id="workbench-shortcuts">常用入口</h2></header>
    <div class="workbench-queue">
      <RouterLink v-for="[name, label] in shortcuts" :key="name" :to="{ name }">
        <strong>{{ label }}</strong><span></span><ArrowRight :size="16" aria-hidden="true" />
      </RouterLink>
    </div>
  </section>
  <section v-if="canOpenAdmin('admin-knowledge')" class="admin-panel workbench-knowledge" aria-labelledby="workbench-knowledge">
    <header class="admin-panel-toolbar">
      <h2 id="workbench-knowledge">知识库待处理</h2>
      <RouterLink class="admin-text-link" :to="{ name: 'admin-knowledge' }">查看院内资料 <ArrowRight :size="15" aria-hidden="true" /></RouterLink>
    </header>
    <p v-if="knowledge.state.value === 'loading'" class="admin-empty" role="status">正在读取知识库待处理事项…</p>
    <div v-else-if="knowledge.state.value === 'error'" class="admin-empty" role="alert">
      知识库摘要加载失败。<button class="admin-button" type="button" @click="knowledge.reload">重试知识库</button>
    </div>
    <div v-else-if="knowledge.state.value === 'ready' && knowledge.data.value" class="workbench-queue">
      <RouterLink :to="{ name: 'admin-knowledge', query: { status: 'DRAFT' } }">
        <div><strong>待发布文档</strong><small>按文档统计，打开最新草稿</small></div>
        <span class="workbench-value">{{ number.format(knowledge.data.value.drafts) }} <small>份</small></span>
        <ArrowRight :size="17" aria-hidden="true" />
      </RouterLink>
      <RouterLink :to="{ name: 'admin-knowledge-index', query: { status: 'PUBLISHED', embedding: 'FAILED' }, hash: '#knowledge-fragment-list' }">
        <div><strong>索引失败片段</strong><small>已发布且可重试的片段</small></div>
        <span class="workbench-value" :class="{ 'admin-negative': knowledge.data.value.failed > 0 }">{{ number.format(knowledge.data.value.failed) }} <small>段</small></span>
        <ArrowRight :size="17" aria-hidden="true" />
      </RouterLink>
    </div>
  </section>

  <div v-if="adminHas('SUPER_ADMIN')" class="workbench-secondary">
    <section class="admin-panel" aria-labelledby="workbench-visits">
      <header class="admin-panel-toolbar"><h2 id="workbench-visits">今日门诊</h2></header>
      <p v-if="visits.state.value === 'loading'" class="admin-empty" role="status">正在读取今日排班与号源…</p>
      <div v-else-if="visits.state.value === 'error'" class="admin-empty" role="alert">
        今日门诊加载失败。<button class="admin-button" type="button" @click="visits.reload">重试今日门诊</button>
      </div>
      <template v-else-if="visits.state.value === 'ready'">
        <div class="workbench-queue">
          <RouterLink v-for="row in counts" :key="row.label" :to="row.to">
            <strong>{{ row.label }}</strong><span class="workbench-value">{{ number.format(row.value) }} <small>{{ row.unit }}</small></span>
            <ArrowRight :size="17" aria-hidden="true" />
          </RouterLink>
        </div>
        <p class="workbench-note admin-muted">按今天出诊统计。余号为当前仍可预约的号源。</p>
      </template>
    </section>

    <section class="admin-panel" aria-labelledby="workbench-calls">
      <header class="admin-panel-toolbar"><h2 id="workbench-calls">AI 调用失败</h2></header>
      <p v-if="calls.state.value === 'loading'" class="admin-empty" role="status">正在读取今日模型调用…</p>
      <div v-else-if="calls.state.value === 'error'" class="admin-empty" role="alert">
        AI 调用摘要加载失败。<button class="admin-button" type="button" @click="calls.reload">重试 AI 调用</button>
      </div>
      <template v-else-if="calls.state.value === 'ready' && calls.data.value">
        <div class="workbench-queue">
          <RouterLink :to="{ name: 'admin-model-calls', query: { ...dates, outcome: 'FAILED' }, hash: '#call-details' }">
            <strong>今日失败尝试</strong>
            <span class="workbench-value" :class="{ 'admin-negative': calls.data.value.failed > 0 }">{{ number.format(calls.data.value.failed) }} <small>次</small></span>
            <ArrowRight :size="17" aria-hidden="true" />
          </RouterLink>
        </div>
        <div v-if="calls.data.value.latest" class="workbench-failure">
          <p><strong>{{ calls.data.value.latest.reason ? (reasons[calls.data.value.latest.reason] ?? calls.data.value.latest.reason) : '未记录原因' }}</strong>
            <small>最近失败 · <time :datetime="calls.data.value.latest.recordedAt">{{ clock.format(new Date(calls.data.value.latest.recordedAt)) }}</time>
              · {{ calls.data.value.model ? observedModelLabel(calls.data.value.model) : '版本未记录' }}</small>
          </p>
          <RouterLink class="admin-text-link" :to="{ name: 'admin-agent-timeline', query: { taskId: calls.data.value.latest.taskId } }">
            查看执行时间线 <ArrowRight :size="15" aria-hidden="true" />
          </RouterLink>
        </div>
        <p v-else-if="!calls.data.value.failed" class="workbench-note admin-muted">今日暂无失败记录。</p>
      </template>
    </section>
  </div>
</template>

<style scoped>
.workbench-heading p { margin: 5px 0 0; }
.workbench-heading button { flex: none; }
.workbench-pending { margin-bottom: 16px; }
.workbench-knowledge { border-color: #cadaf0; }
.workbench-knowledge .admin-panel-toolbar { background: #eef4ff; border-radius: 8px 8px 0 0; flex-wrap: wrap; }
.workbench-queue a { display: grid; grid-template-columns: minmax(0, 1fr) auto auto; align-items: center; gap: 12px;
  min-height: 60px; padding: 12px 18px; border-top: 1px solid var(--admin-border); }
.workbench-queue a:hover { background: #f3f7ff; }
.workbench-queue a:focus-visible { outline-offset: -3px; }
.workbench-queue a > svg { color: var(--admin-blue); }
.workbench-queue a small, .workbench-failure small { color: var(--admin-muted); font-size: 13px; font-weight: 400; }
.workbench-queue a div small, .workbench-failure small { display: block; margin-top: 2px; }
.workbench-value { font-size: 22px; font-weight: 680; font-variant-numeric: tabular-nums; white-space: nowrap; }
.workbench-secondary { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; margin-top: 16px; align-items: start; }
.workbench-note, .workbench-failure { margin: 0; padding: 12px 18px; border-top: 1px solid var(--admin-border); }
.workbench-failure { display: flex; flex-wrap: wrap; gap: 8px 14px; align-items: center; justify-content: space-between; }
.workbench-failure p { margin: 0; overflow-wrap: anywhere; }
@media (max-width: 950px) { .workbench-secondary { grid-template-columns: minmax(0, 1fr); } }
</style>
