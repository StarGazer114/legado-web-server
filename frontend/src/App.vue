<template>
  <AppShell v-if="!isFullscreenRoute">
    <router-view v-slot="{ Component }">
      <KeepAlive :include="['HomeView', 'BookshelfView', 'ExploreView', 'SettingsView']">
        <component :is="Component" />
      </KeepAlive>
    </router-view>
  </AppShell>
  <router-view v-else />

  <LoginModal @logged-in="onLoggedIn" />

  <div class="toast-stack" aria-live="polite">
    <div
      v-for="item in toast.items"
      :key="item.id"
      class="toast-item"
      :class="item.type"
    >
      {{ item.text }}
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import AppShell from '@/components/AppShell.vue'
import LoginModal from '@/components/LoginModal.vue'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import { useLocalCacheStore } from '@/stores/localCache'
import { useReaderStore } from '@/stores/reader'
import { useToastStore } from '@/stores/toast'

const route = useRoute()
const app = useAppStore()
const auth = useAuthStore()
const localCache = useLocalCacheStore()
const reader = useReaderStore()
const toast = useToastStore()

const isFullscreenRoute = computed(() => Boolean(route.meta.fullscreen))

async function bootstrapAuthedData() {
  await Promise.all([
    reader.loadConfigAndFonts(),
    reader.loadShelf(app.shelfSort),
    app.loadSyncStatus(),
    localCache.flushPendingProgress(),
  ])
}

async function onLoggedIn() {
  await bootstrapAuthedData()
}

onMounted(async () => {
  void localCache.init()
  await auth.checkStatus()
  if (!auth.authEnabled || auth.authenticated) {
    await bootstrapAuthedData()
  }
})
</script>
