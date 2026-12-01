<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  adminHas, agentSettingsError, readAgentModelConfiguration, readHospitalInitialization,
  readKnowledgeIndexSummary, saveHospitalInitialization, type HospitalRules,
} from '../api/admin'
import { useKnowledgeRead } from './useKnowledgeRead'

const router = useRouter()
const setup = useKnowledgeRead(readHospitalInitialization)
const model = useKnowledgeRead(readAgentModelConfiguration)
const canReadIndex = adminHas('KNOWLEDGE')
const index = useKnowledgeRead(signal => canReadIndex ? readKnowledgeIndexSummary(signal) : Promise.resolve(undefined))
const steps = ['运行环境', '医院资料与规则', '核对与完成']
const step = ref(0)
const name = ref('')
const contact = ref('')
const rules = ref<HospitalRules>()
const busy = ref(false)
const error = ref('')

function editable(policy: HospitalRules) {
  return { ...policy, cancellationCutoff: policy.cancellationCutoff.slice(0, 5) }
}

watch(setup.data, data => {
  if (!data || rules.value) return
  name.value = data.name
  contact.value = data.contact
  rules.value = editable(data.rules)
  if (data.required && data.name && data.contact) step.value = 2
})

const modelStatus = computed(() => {
  if (model.state.value === 'loading') return '正在读取配置…'
  const current = model.data.value
  if (model.state.value !== 'ready' || !current || current.mode === 'UNKNOWN') return '暂时无法读取配置'
  if (current.mode === 'DEMO') return '当前使用演示规则'
  const modelName = current.provider?.modelName
  return modelName ? `${modelName} 已配置，可在模型配置页测试连接` : '已配置，可在模型配置页测试连接'
})

const indexStatus = computed(() => {
  if (!canReadIndex) return '需要知识库权限检查'
  if (index.state.value === 'loading') return '正在检查连接…'
  if (index.state.value !== 'ready' || !index.data.value) return '暂时无法读取状态'
  const status = index.data.value.status
  return status === 'REACHABLE' ? '可连接' : status === 'DISABLED' ? '未启用' : '暂不可用'
})

function go(next: number) {
  error.value = ''
  step.value = next
}

function resetRules() {
  if (setup.data.value) rules.value = editable(setup.data.value.defaults)
}

async function save(complete: boolean) {
  if (busy.value || !rules.value) return
  error.value = ''
  busy.value = true
  try {
    await saveHospitalInitialization({ name: name.value, contact: contact.value, ...rules.value }, complete)
    if (complete) await router.replace({ name: 'admin-home' })
    else go(2)
  } catch (failure) {
    error.value = agentSettingsError(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <h1 class="admin-page-title">系统初始化</h1>
  <section class="admin-panel" aria-label="医院系统初始化" :aria-busy="busy">
    <p v-if="setup.state.value === 'loading'" class="admin-empty" role="status">正在读取运行环境…</p>
    <div v-else-if="setup.state.value !== 'ready' || !setup.data.value || !rules" class="admin-empty" role="alert">
      暂时无法读取初始化状态。请检查服务连接后重试。
      <button type="button" class="admin-button" @click="setup.reload">重试</button>
    </div>
    <div v-else-if="!setup.data.value.required" class="catalog-editor">
      <p>此系统已可进入工作台。</p>
      <RouterLink class="admin-text-link" :to="{ name: 'admin-home' }">进入工作台</RouterLink>
    </div>
    <div v-else class="catalog-editor">
      <ol class="initialization-steps" aria-label="初始化步骤">
        <li v-for="(label, i) in steps" :key="label" :aria-current="i === step ? 'step' : undefined">
          <strong v-if="i === step">{{ label }}</strong><span v-else>{{ label }}</span>
        </li>
      </ol>
      <p v-if="error" class="admin-form-error" role="alert">{{ error }}</p>
      <section v-if="step === 0" aria-labelledby="initial-environment">
        <h2 id="initial-environment">检查运行环境</h2>
        <dl class="initialization-summary">
          <dt>数据库</dt><dd>已连接<span v-if="setup.data.value.schemaVersion"> · 表结构版本 {{ setup.data.value.schemaVersion }}</span></dd>
          <dt>聊天模型</dt><dd>{{ modelStatus }} · <RouterLink class="admin-text-link" :to="{ name: 'admin-model-config' }">模型配置</RouterLink></dd>
          <dt>知识索引</dt><dd>{{ indexStatus }}</dd>
        </dl>
        <p class="admin-muted">模型和知识索引可以稍后配置。</p>
        <button type="button" class="admin-button admin-button--primary" @click="go(1)">继续填写资料</button>
      </section>
      <form v-else-if="step === 1" @submit.prevent="save(false)">
        <h2>填写医院资料与规则</h2>
        <fieldset class="catalog-fields" :disabled="busy">
          <label>医院名称<input v-model.trim="name" class="admin-input" required maxlength="100"></label>
          <label>门诊咨询电话<input v-model.trim="contact" class="admin-input" type="tel" required maxlength="100"></label>
          <label>可排班至今天之后（天）<input v-model.number="rules.scheduleDays" class="admin-input" type="number" min="1" max="90" required></label>
          <label>患者查号范围（含当天）<input v-model.number="rules.patientDays" class="admin-input" type="number" min="1" :max="Math.min(90, rules.scheduleDays + 1)" required></label>
          <label>就诊前一天取消与改约截止<input v-model="rules.cancellationCutoff" class="admin-input" type="time" required></label>
          <label>开诊前可提早签到（分钟）<input v-model.number="rules.checkInLead" class="admin-input" type="number" min="0" max="120" required></label>
        </fieldset>
        <p class="admin-muted">时间按北京时间执行。保存后可退出，下次登录继续核对。</p>
        <div class="catalog-actions">
          <button type="button" class="admin-button" :disabled="busy" @click="go(0)">返回</button>
          <button type="button" class="admin-button" :disabled="busy" @click="resetRules">恢复默认规则</button>
          <button class="admin-button admin-button--primary" :disabled="busy">保存草稿并核对</button>
        </div>
      </form>
      <section v-else aria-labelledby="initial-review">
        <h2 id="initial-review">核对医院配置</h2>
        <dl class="initialization-summary">
          <dt>医院</dt><dd>{{ name }} · {{ contact }}</dd>
          <dt>排班与查号</dt><dd>可排到今天之后第 {{ rules.scheduleDays }} 天，患者可查询含当天的 {{ rules.patientDays }} 天。</dd>
          <dt>取消与签到</dt><dd>就诊前一天 {{ rules.cancellationCutoff }} 截止取消及改约，开诊前 {{ rules.checkInLead }} 分钟可签到。</dd>
        </dl>
        <p class="admin-muted">完成后进入工作台。患者预约会在基础数据准备好并确认开放后生效。</p>
        <div class="catalog-actions">
          <button type="button" class="admin-button" :disabled="busy" @click="go(1)">返回修改</button>
          <button type="button" class="admin-button admin-button--primary" :disabled="busy" @click="save(true)">完成初始化</button>
        </div>
      </section>
    </div>
  </section>
</template>

<style scoped>
.initialization-steps { display: flex; flex-wrap: wrap; column-gap: 28px; row-gap: 8px; margin: 0 0 20px; padding-left: 22px; }
.initialization-summary { display: grid; grid-template-columns: minmax(0, 7em) minmax(0, 1fr); gap: 8px 14px; margin: 12px 0; }
.initialization-summary dd { margin: 0; overflow-wrap: anywhere; }
</style>
