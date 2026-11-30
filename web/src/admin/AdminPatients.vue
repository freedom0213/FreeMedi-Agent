<script setup lang="ts">
import { ref } from 'vue'
import { agentSettingsError, createPatientAccount, listPatientAccounts, resetPatientPassword,
  type PatientAccountRow, type TemporaryPassword } from '../api/admin'
import { formatHospitalDateTime } from '../api/portal'
import { useKnowledgeRead } from './useKnowledgeRead'

const search = ref('')
const query = ref('')
const patients = useKnowledgeRead(signal => listPatientAccounts(query.value, signal))
const editor = ref<{ username: string; displayName: string }>()
const resetting = ref<PatientAccountRow>()
const temporary = ref<{ username: string; secret: TemporaryPassword }>()
const error = ref('')
const busy = ref(false)

function searchPatients() {
  const next = search.value.trim()
  if (next === query.value) patients.reload()
  else query.value = next
}

function openCreate() {
  error.value = ''
  resetting.value = undefined
  editor.value = { username: '', displayName: '' }
}

function openReset(row: PatientAccountRow) {
  error.value = ''
  editor.value = undefined
  resetting.value = row
}

async function save() {
  const target = resetting.value
  const account = editor.value
  if (busy.value || (!target && !account)) return
  busy.value = true
  error.value = ''
  temporary.value = undefined
  try {
    if (target) {
      temporary.value = { username: target.username, secret: await resetPatientPassword(target.id) }
    } else if (account) {
      temporary.value = { username: account.username, secret: await createPatientAccount(account) }
    }
    editor.value = undefined
    resetting.value = undefined
    patients.reload()
  } catch (failure) {
    error.value = agentSettingsError(failure)
  } finally {
    busy.value = false
  }
}

function stateLabel(row: PatientAccountRow) {
  if (row.status !== 'ACTIVE') return '已停用'
  if (!row.temporaryPasswordExpiresAt) return '可登录'
  return Date.parse(row.temporaryPasswordExpiresAt) > Date.now() ? '待修改密码' : '临时密码已过期'
}
</script>

<template>
  <h1 class="admin-page-title">患者账号</h1>
  <section class="admin-panel" aria-label="患者账号管理">
    <header class="admin-panel-toolbar">
      <h2>账号列表</h2>
      <button type="button" class="admin-button admin-button--primary" :disabled="busy" @click="openCreate">新增患者账号</button>
    </header>

    <p v-if="error" class="admin-form-error catalog-message" role="alert">{{ error }}</p>
    <section v-if="temporary" class="catalog-editor" aria-labelledby="patient-temporary-title">
      <h2 id="patient-temporary-title">临时密码</h2>
      <p role="status">账号 {{ temporary.username }} 的临时密码已生成。</p>
      <p class="patient-secret"><code>{{ temporary.secret.password }}</code></p>
      <p>仅在此处显示。请交给该患者，有效至 {{ formatHospitalDateTime(temporary.secret.expiresAt) }}。</p>
      <button type="button" class="admin-button" @click="temporary = undefined">关闭临时密码</button>
    </section>

    <form v-if="editor" class="catalog-editor" aria-label="新增患者账号" @submit.prevent="save">
      <h2>新增患者账号</h2>
      <fieldset class="catalog-fields" :disabled="busy">
        <label>登录账号
          <input v-model.trim="editor.username" class="admin-input" required maxlength="64"
            pattern="[A-Za-z0-9._\-]+" title="使用英文字母、数字、点、下划线或短横线" autocomplete="off">
        </label>
        <label>显示名称<input v-model.trim="editor.displayName" class="admin-input" required maxlength="100"></label>
      </fieldset>
      <div class="catalog-actions">
        <button type="submit" class="admin-button admin-button--primary" :disabled="busy">创建并生成临时密码</button>
        <button type="button" class="admin-button" :disabled="busy" @click="editor = undefined; error = ''">取消</button>
      </div>
    </form>

    <form v-if="resetting" class="catalog-editor" aria-label="确认重置患者密码" @submit.prevent="save">
      <h2>重置密码</h2>
      <p>确定为 {{ resetting.displayName }}（{{ resetting.username }}）重置密码？原密码和已登录的患者会话将失效。</p>
      <div class="catalog-actions">
        <button type="submit" class="admin-button admin-button--primary" :disabled="busy">确认重置密码</button>
        <button type="button" class="admin-button" :disabled="busy" @click="resetting = undefined; error = ''">取消</button>
      </div>
    </form>

    <form class="admin-panel-toolbar patient-search" @submit.prevent="searchPatients">
      <label>搜索患者<input v-model="search" class="admin-input" type="search" maxlength="100" placeholder="账号或显示名称"></label>
      <button type="submit" class="admin-button">查询</button>
    </form>
    <p v-if="patients.state.value === 'loading'" class="admin-empty" role="status">正在读取患者账号…</p>
    <p v-else-if="patients.state.value !== 'ready'" class="admin-empty" role="alert">无法读取患者账号。
      <button type="button" class="admin-button" @click="patients.reload">重试</button>
    </p>
    <p v-else-if="!patients.data.value?.length" class="admin-empty">{{ query ? '未找到匹配的患者账号。' : '暂无患者账号。' }}</p>
    <div v-else class="admin-table-scroll" role="region" aria-label="患者账号列表" tabindex="0">
      <table class="admin-table">
        <thead><tr><th scope="col">登录账号</th><th scope="col">显示名称</th><th scope="col">状态</th><th scope="col">操作</th></tr></thead>
        <tbody><tr v-for="row in patients.data.value" :key="row.id">
          <th scope="row">{{ row.username }}</th><td>{{ row.displayName }}</td><td>{{ stateLabel(row) }}</td>
          <td><button type="button" class="admin-button" :disabled="busy || row.status !== 'ACTIVE'"
            :aria-label="'重置密码 · ' + row.username" @click="openReset(row)">重置密码</button></td>
        </tr></tbody>
      </table>
      <p v-if="patients.data.value.length === 50" class="admin-muted patient-list-note">最多显示 50 条，可按账号或显示名称缩小范围。</p>
    </div>
  </section>
</template>

<style scoped>
.patient-search { justify-content: flex-start; align-items: end; }
.patient-search label { display: grid; gap: 6px; }
.patient-secret { overflow-wrap: anywhere; user-select: all; }
.patient-list-note { padding: 0 18px; }
</style>
