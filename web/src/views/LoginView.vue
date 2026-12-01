<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import axios from 'axios'
import AppShell from '../components/AppShell.vue'
import PatientPasswordInput from '../components/PatientPasswordInput.vue'
import { login, loginTarget } from '../api/auth'
import { errorMessage } from '../api/http'

const route = useRoute()
const next = computed(() => loginTarget(route.query.next))
const registeredUsername = window.history.state?.registeredPatientUsername
const username = ref(route.query.reason === 'registered' && typeof registeredUsername === 'string' ? registeredUsername : '')
const password = ref('')
const busy = ref(false)
const error = ref('')

async function submit() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await login(username.value.trim(), password.value, next.value)
  } catch (failure) {
    error.value = axios.isAxiosError(failure) && failure.response?.status === 401
      ? '账号或密码不正确。'
      : errorMessage(failure)
    busy.value = false
  } finally {
    password.value = ''
  }
}
</script>

<template>
  <AppShell v-slot="{ hospital }">
    <div class="page-wrap patient-auth-page">
      <form class="patient-auth-card" @submit.prevent="submit">
        <h1>患者登录</h1>
        <p>登录后可预约挂号并查看本人的就诊记录。</p>
        <p v-if="route.query.reason === 'password-changed'" role="status">密码已修改，请使用新密码登录。</p>
        <p v-if="route.query.reason === 'registered'" role="status">注册成功，请使用刚创建的账号登录。</p>
        <label>账号
          <input v-model="username" name="username" autocomplete="username" required maxlength="64" :disabled="busy" />
        </label>
        <div class="patient-auth-field">
          <label for="login-password">密码</label>
          <PatientPasswordInput id="login-password" v-model="password" name="password" autocomplete="current-password"
            required maxlength="72" :disabled="busy" />
        </div>
        <p v-if="error" class="patient-auth-error" role="alert">{{ error }}</p>
        <button class="button-primary" type="submit" :disabled="busy">{{ busy ? '登录中…' : '登录' }}</button>
        <RouterLink class="button-secondary" :to="{ name: 'patient-register', query: { next: next === '/' ? undefined : next } }">
          注册患者账号
        </RouterLink>
        <details class="forgot-password">
          <summary>忘记密码</summary>
          <p>请联系院方账号服务人员重置密码。使用院方提供的临时密码登录后，请先设置新密码。</p>
          <p v-if="hospital?.contact">院方联系方式 {{ hospital.contact }}</p>
        </details>
      </form>
    </div>
  </AppShell>
</template>

<style scoped src="./patient-auth.css"></style>

<style scoped>
.forgot-password summary { cursor: pointer; color: var(--ink); font-size: 14px; }
.forgot-password p { margin-top: 7px; }
</style>
