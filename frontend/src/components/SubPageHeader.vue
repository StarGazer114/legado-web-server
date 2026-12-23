<template>
  <div class="subpage-header">
    <router-link to="/settings" class="back-pill">
      <ArrowLeft :size="16" :stroke-width="2" />
      <span>返回设置</span>
    </router-link>
    <span v-if="title" class="crumb-sep">/</span>
    <span v-if="title" class="crumb-title">{{ title }}</span>
  </div>
</template>

<script setup lang="ts">
import { ArrowLeft } from 'lucide-vue-next'

defineProps<{ title?: string }>()
</script>

<style scoped>
.subpage-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}

.back-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px 0 11px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  font-size: 13px;
  font-weight: 500;
  text-decoration: none;
  transition: background-color 150ms var(--ease-standard), border-color 150ms var(--ease-standard);
}

.back-pill:hover {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: var(--md-primary);
}

.crumb-sep {
  color: var(--md-outline);
  font-size: 13px;
}

.crumb-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
}
</style>
