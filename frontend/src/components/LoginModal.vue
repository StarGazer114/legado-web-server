<template>
  <div v-if="auth.showLoginModal" class="login-backdrop" role="dialog" aria-modal="true" aria-label="登录阅读服务">
    <form class="login-card surface-card" @submit.prevent="submit">
      <div class="login-header">
        <div class="login-badge">
          <BookOpen :size="22" :stroke-width="1.8" />
        </div>
        <div>
          <h2>登录阅读服务器</h2>
          <p>输入服务器账号密码以访问书架与 WebDAV 同步</p>
        </div>
      </div>

      <label class="field-group">
        <span>用户名</span>
        <input
          v-model="username"
          class="field-input"
          type="text"
          autocomplete="username"
          placeholder="admin"
          required
          autofocus
        />
      </label>

      <label class="field-group">
        <span>密码</span>
        <input
          v-model="password"
          class="field-input"
          type="password"
          autocomplete="current-password"
          placeholder="输入登录密码"
          required
        />
      </label>

      <p v-if="errorMsg" class="login-error" role="alert">{{ errorMsg }}</p>

      <button class="btn btn-primary login-submit" type="submit" :disabled="loading">
        {{ loading ? '正在验证...' : '登录' }}
      </button>
    </form>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { BookOpen } from 'lucide-vue-next'
import { useAuthStore } from '@/stores/auth'

const emit = defineEmits<{ (e: 'logged-in'): void }>()
const auth = useAuthStore()
const username = ref('admin')
const password = ref('')
const errorMsg = ref('')
const loading = ref(false)

async function submit() {
  errorMsg.value = ''
  loading.value = true
  const err = await auth.login(username.value.trim(), password.value)
  loading.value = false
  if (err) {
    errorMsg.value = err
  } else {
    password.value = ''
    emit('logged-in')
  }
}
</script>

<style scoped>
.login-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1500;
  background: rgba(15, 20, 18, 0.52);
  backdrop-filter: blur(8px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.login-card {
  width: 100%;
  max-width: 400px;
  padding: 28px;
  display: flex;
  flex-direction: column;
  gap: 18px;
  box-shadow: 0 24px 64px rgba(0, 0, 0, 0.24);
}

.login-header {
  display: flex;
  align-items: center;
  gap: 14px;
}

.login-badge {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.login-header h2 {
  margin: 0 0 4px;
  font-size: 19px;
  font-weight: 600;
}

.login-header p {
  margin: 0;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

.field-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.login-error {
  margin: 0;
  padding: 9px 12px;
  border-radius: var(--radius-sm);
  background: var(--md-danger-bg);
  color: var(--md-danger);
  font-size: 13px;
}

.login-submit {
  width: 100%;
  height: 44px;
  font-size: 15px;
}
</style>
