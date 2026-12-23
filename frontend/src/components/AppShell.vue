<template>
  <div class="shell-layout">
    <!-- Desktop MD3 Navigation Rail (4 tabs: Home / Bookshelf / Explore / Settings) -->
    <aside class="nav-rail" aria-label="主导航">
      <router-link to="/" class="rail-brand" title="Legado Web">
        <BookOpen :size="22" :stroke-width="1.9" />
      </router-link>

      <nav class="rail-links">
        <router-link
          v-for="item in navItems"
          :key="item.to"
          :to="item.to"
          class="rail-item"
          :class="{ active: isActive(item.to) }"
        >
          <span class="rail-pill">
            <component :is="item.icon" :size="20" :stroke-width="1.8" />
          </span>
          <span class="rail-label">{{ item.label }}</span>
        </router-link>
      </nav>

      <div class="rail-footer">
        <button
          class="icon-btn"
          :title="app.darkMode ? '切换浅色外观' : '切换深色外观'"
          :aria-label="app.darkMode ? '切换浅色外观' : '切换深色外观'"
          @click="app.darkMode = !app.darkMode"
        >
          <Sun v-if="app.darkMode" :size="19" :stroke-width="1.75" />
          <Moon v-else :size="19" :stroke-width="1.75" />
        </button>

        <button
          v-if="auth.authEnabled && auth.authenticated"
          class="icon-btn"
          title="退出登录"
          aria-label="退出登录"
          @click="auth.logout()"
        >
          <LogOut :size="18" :stroke-width="1.75" />
        </button>
      </div>
    </aside>

    <!-- Main page content -->
    <main class="shell-main">
      <slot />
    </main>

    <!-- Mobile MD3 Floating Capsule Navigation Bar (legado-with-MD3 FloatingNavigationContainer style) -->
    <div class="floating-nav-wrap">
      <nav class="bottom-nav" aria-label="底部导航">
        <router-link
          v-for="item in navItems"
          :key="item.to"
          :to="item.to"
          class="bottom-item"
          :class="{ active: isActive(item.to) }"
        >
          <span class="bottom-pill">
            <component :is="item.icon" :size="20" :stroke-width="1.85" />
          </span>
          <span class="bottom-label">{{ item.label }}</span>
        </router-link>
      </nav>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useRoute } from 'vue-router'
import { BookOpen, Compass, Home, Library, LogOut, Moon, Settings, Sun } from 'lucide-vue-next'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const app = useAppStore()
const auth = useAuthStore()

const navItems = [
  { to: '/', label: '首页', icon: Home },
  { to: '/bookshelf', label: '书架', icon: Library },
  { to: '/explore', label: '发现', icon: Compass },
  { to: '/settings', label: '设置', icon: Settings },
]

function isActive(path: string) {
  if (path === '/') return route.path === '/'
  return route.path === path || route.path.startsWith(`${path}/`)
}
</script>

<style scoped>
.shell-layout {
  min-height: 100vh;
  display: flex;
  background: var(--md-surface);
  color: var(--md-on-surface);
}

.nav-rail {
  position: fixed;
  top: 0;
  left: 0;
  bottom: 0;
  width: var(--rail-width);
  background: var(--md-surface-container-low);
  border-right: 1px solid var(--md-outline-variant);
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 16px 0 18px;
  z-index: 50;
}

.rail-brand {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  background: var(--md-primary);
  color: var(--md-on-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 24px;
  text-decoration: none;
  transition: transform 160ms var(--ease-standard);
}

.rail-brand:hover {
  transform: scale(1.04);
}

.rail-links {
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 100%;
  align-items: center;
  flex: 1;
}

.rail-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  text-decoration: none;
  color: var(--md-on-surface-variant);
  width: 100%;
  padding: 2px 0;
}

.rail-pill {
  width: 54px;
  height: 34px;
  border-radius: var(--radius-pill);
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 180ms var(--ease-standard), color 180ms var(--ease-standard);
}

.rail-item:hover .rail-pill {
  background: var(--md-surface-container);
  color: var(--md-on-surface);
}

.rail-item.active {
  color: var(--md-on-surface);
}

.rail-item.active .rail-pill {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.rail-label {
  font-size: 11.5px;
  font-weight: 500;
}

.rail-footer {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.shell-main {
  flex: 1;
  margin-left: var(--rail-width);
  min-width: 0;
}

.floating-nav-wrap {
  display: none;
}

@media (max-width: 768px) {
  .nav-rail {
    display: none;
  }

  .shell-main {
    margin-left: 0;
    padding-bottom: calc(88px + env(safe-area-inset-bottom, 0px));
  }

  .floating-nav-wrap {
    display: flex;
    justify-content: center;
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    padding: 0 18px calc(12px + env(safe-area-inset-bottom, 0px));
    z-index: 80;
    pointer-events: none;
  }

  .bottom-nav {
    pointer-events: auto;
    width: min(410px, 100%);
    height: 64px;
    padding: 6px 8px;
    border-radius: 999px;
    background: color-mix(in srgb, var(--md-surface-elevated) 88%, transparent);
    backdrop-filter: blur(18px) saturate(1.4);
    -webkit-backdrop-filter: blur(18px) saturate(1.4);
    border: 1px solid var(--md-outline-variant);
    box-shadow: 0 10px 30px rgba(0, 0, 0, 0.12);
    display: grid;
    grid-template-columns: repeat(4, 1fr);
    align-items: center;
    gap: 2px;
  }

  .bottom-item {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    text-decoration: none;
    color: var(--md-on-surface-variant);
    height: 52px;
    border-radius: 999px;
    transition: background-color 180ms var(--ease-standard), color 180ms var(--ease-standard);
  }

  .bottom-pill {
    width: 54px;
    height: 28px;
    border-radius: var(--radius-pill);
    display: flex;
    align-items: center;
    justify-content: center;
    transition: background-color 180ms var(--ease-standard);
  }

  .bottom-item.active {
    color: var(--md-on-surface);
  }

  .bottom-item.active .bottom-pill {
    background: var(--md-primary-container);
    color: var(--md-on-primary-container);
  }

  .bottom-label {
    font-size: 11px;
    font-weight: 600;
  }
}
</style>
