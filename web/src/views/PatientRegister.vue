<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import axios from 'axios'
import AppShell from '../components/AppShell.vue'
import PatientPasswordInput from '../components/PatientPasswordInput.vue'
import { checkPatientUsername, loginTarget, registerPatient } from '../api/auth'
import { errorMessage } from '../api/http'

const route = useRoute()
const router = useRouter()
const next = computed(() => {
  const target = loginTarget(route.query.next)
  return target === '/' ? undefined : target
})
const username = ref('')
const displayName = ref('')
const password = ref('')
const confirmation = ref('')
const busy = ref(false)
const error = ref('')
const availability = ref<'idle' | 'checking' | 'available' | 'taken' | 'unavailable'>('idle')
const validUsername = computed(() => /^[A-Za-z0-9._-]{1,64}$/.test(username.value))
const usernameInvalid = computed(() => (!!username.value && !validUsername.value) || availability.value === 'taken')
const usernameHint = computed(() => {
  if (username.value && !validUsername.value) return '账号格式有误。请使用英文字母、数字、点、下划线或短横线。'
  return {
    idle: '可使用英文字母、数字、点、下划线和短横线。',
    checking: '正在检查账号…',
    available: '此账号可用。',
    taken: '该账号已被使用，请换一个账号。',
    unavailable: '暂时无法检查账号。提交注册时会再次核对。',
  }[availability.value]
})

const passwordIssue = computed(() => {
  const value = password.value
  if (!value) return ''
  if (!value.trim()) return '密码不能全是空白字符。'
  const length = Array.from(value).length
  if (length < 12) return `密码至少需要 12 个字符，当前 ${length} 个。`
  if (new TextEncoder().encode(value).length > 72) return '密码超过 72 个 UTF-8 字节，请缩短一些。'
  if (/\p{Cc}/u.test(value)) return '密码含有控制字符，请移除后再试。'
  return ''
})
const passwordsDiffer = computed(() => !!confirmation.value && confirmation.value !== password.value)

let cancelUsernameCheck: (() => void) | undefined
watch(username, (account, _, onCleanup) => {
  availability.value = 'idle'
  if (!validUsername.value) return

  availability.value = 'checking'
  const controller = new AbortController()
  const timer = window.setTimeout(async () => {
    try {
      const available = await checkPatientUsername(account, controller.signal)
      if (!controller.signal.aborted) availability.value = available ? 'available' : 'taken'
    } catch {
      if (!controller.signal.aborted) availability.value = 'unavailable'
    }
  }, 350)
  cancelUsernameCheck = () => {
    window.clearTimeout(timer)
    controller.abort()
  }
  onCleanup(cancelUsernameCheck)
})

async function submit() {
  if (busy.value || !validUsername.value || availability.value === 'taken'
    || !password.value || passwordIssue.value || confirmation.value !== password.value) return
  error.value = ''
  busy.value = true
  if (availability.value === 'checking') {
    cancelUsernameCheck?.()
    availability.value = 'unavailable'
  }
  const account = username.value.trim()
  try {
    await registerPatient(account, displayName.value.trim(), password.value)
    password.value = ''
    confirmation.value = ''
    await router.replace({ name: 'login', query: { reason: 'registered', next: next.value },
      state: { registeredPatientUsername: account } })
  } catch (failure) {
    if (axios.isAxiosError(failure) && failure.response?.status === 409) availability.value = 'taken'
    else error.value = errorMessage(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <AppShell>
    <div class="page-wrap patient-auth-page">
      <form class="patient-auth-card" @submit.prevent="submit">
        <h1>注册患者账号</h1>
        <div class="patient-auth-field">
          <label for="register-username">账号</label>
          <input id="register-username" v-model.trim="username" name="username" autocomplete="username" required maxlength="64"
            pattern="[A-Za-z0-9._\-]{1,64}" autocapitalize="none" spellcheck="false" aria-describedby="register-username-status"
            :aria-invalid="usernameInvalid" :disabled="busy" />
          <small id="register-username-status" role="status"
            :class="{ 'patient-auth-error': usernameInvalid, 'patient-auth-success': availability === 'available' }">{{ usernameHint }}</small>
        </div>
        <label>显示名称
          <input v-model.trim="displayName" name="displayName" autocomplete="nickname" required maxlength="100" :disabled="busy" />
        </label>
        <div class="patient-auth-field">
          <label for="register-password">密码</label>
          <PatientPasswordInput id="register-password" v-model="password" name="password" autocomplete="new-password"
            required maxlength="72" aria-describedby="register-password-status" :aria-invalid="!!passwordIssue" :disabled="busy" />
          <small id="register-password-status" role="status"
            :class="{ 'patient-auth-error': passwordIssue, 'patient-auth-success': password && !passwordIssue }">
            {{ passwordIssue || (password ? '密码符合要求。' : '至少 12 个字符，最多 72 个 UTF-8 字节。') }}
          </small>
        </div>
        <div class="patient-auth-field">
          <label for="register-password-confirmation">确认密码</label>
          <PatientPasswordInput id="register-password-confirmation" v-model="confirmation" label="确认密码" name="passwordConfirmation"
            autocomplete="new-password" required maxlength="72" aria-describedby="register-confirmation-status"
            :aria-invalid="passwordsDiffer" :disabled="busy" />
          <small id="register-confirmation-status" class="patient-auth-error confirmation-status" role="status">
            {{ passwordsDiffer ? '两次输入的密码不一致。' : '' }}
          </small>
        </div>
        <p v-if="error" class="patient-auth-error" role="alert">{{ error }}</p>
        <button class="button-primary" type="submit" :disabled="busy || usernameInvalid || !!passwordIssue || passwordsDiffer">
          {{ busy ? '注册中…' : '注册' }}
        </button>
        <RouterLink class="button-secondary" :to="{ name: 'login', query: { next } }">返回登录</RouterLink>
      </form>
    </div>
  </AppShell>
</template>

<style scoped src="./patient-auth.css"></style>

<style scoped>
.confirmation-status:empty { margin-top: -7px; }
</style>
