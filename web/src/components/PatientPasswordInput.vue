<script setup lang="ts">
import { ref, watch } from 'vue'
import { Eye, EyeClosed } from 'lucide-vue-next'

defineOptions({ inheritAttrs: false })
const props = defineProps<{ id: string; disabled?: boolean; label?: string }>()
const password = defineModel<string>({ required: true })
const visible = ref(false)
watch(password, value => { if (!value) visible.value = false })
</script>

<template>
  <div class="password-input">
    <input v-bind="$attrs" :id="props.id" v-model="password" :type="visible ? 'text' : 'password'" :disabled="props.disabled" />
    <button type="button" :aria-label="(visible ? '隐藏' : '显示') + (props.label ?? '密码')" :aria-controls="props.id"
      :disabled="props.disabled" @click="visible = !visible">
      <Eye v-if="visible" :size="19" aria-hidden="true" />
      <EyeClosed v-else :size="19" aria-hidden="true" />
    </button>
  </div>
</template>

<style scoped>
.password-input { position: relative; min-width: 0; }
.password-input input { width: 100%; min-height: 44px; padding: 8px 10px; padding-inline-end: 48px; border: 1px solid var(--line-strong); border-radius: 6px; color: var(--ink); }
.password-input input::-ms-reveal { display: none; }
.password-input button { position: absolute; inset-block: 0; inset-inline-end: 0; width: 44px; display: grid; place-items: center; padding: 0; border: 0; border-radius: 6px; background: transparent; color: var(--ink-soft); cursor: pointer; }
.password-input button:hover:not(:disabled) { color: var(--brand-plum); }
.password-input button:focus-visible { outline-offset: -3px; }
.password-input button:disabled { opacity: .55; cursor: default; }
</style>
