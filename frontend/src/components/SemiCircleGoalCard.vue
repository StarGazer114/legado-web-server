<template>
  <section class="goal-card" @click="openEdit">
    <div class="goal-head">
      <div class="goal-title-row">
        <Target :size="19" class="goal-ico" />
        <h2>今日阅读目标</h2>
      </div>
      <button
        class="edit-btn"
        title="设置每日阅读目标"
        aria-label="设置每日阅读目标"
        @click.stop="openEdit"
      >
        <Pencil :size="15" />
      </button>
    </div>

    <!-- 180-degree Semi-Circle Progress Ring (replicates SemiCircleProgress) -->
    <div class="semi-wrap" :aria-label="`今日已读 ${todayMinutes} 分钟，目标 ${goalMinutes} 分钟`">
      <svg viewBox="0 0 240 132" class="semi-svg" aria-hidden="true">
        <path
          d="M 20 118 A 100 100 0 0 1 220 118"
          fill="none"
          class="arc-track"
          stroke-width="15"
          stroke-linecap="round"
        />
        <path
          d="M 20 118 A 100 100 0 0 1 220 118"
          fill="none"
          class="arc-progress"
          stroke-width="15"
          stroke-linecap="round"
          :stroke-dasharray="arcLength"
          :stroke-dashoffset="dashOffset"
        />
      </svg>
      <div class="semi-center">
        <div class="goal-value">
          <span class="cur">{{ todayMinutes }}</span>
          <span class="slash"> / </span>
          <span class="target">{{ goalMinutes }}</span>
        </div>
        <div class="goal-unit">分钟</div>
      </div>
    </div>

    <!-- Edit Goal Modal -->
    <Teleport to="body">
      <div v-if="editing" class="modal-mask" @click.self="editing = false">
        <div class="modal-card surface-card" role="dialog" aria-label="设置每日阅读目标">
          <h3>设置每日阅读目标</h3>
          <p class="modal-desc">设定你每天希望阅读的时长（分钟），在阅读器中保持页面活跃会自动累计。</p>
          <div class="preset-row">
            <button
              v-for="m in [15, 30, 45, 60, 90, 120]"
              :key="m"
              class="preset-chip"
              :class="{ active: draftMinutes === m }"
              @click="draftMinutes = m"
            >
              {{ m }} 分钟
            </button>
          </div>
          <label class="field-label">
            <span>自定义目标（1 - 1440 分钟）</span>
            <input
              v-model.number="draftMinutes"
              class="field-input"
              type="number"
              min="1"
              max="1440"
              @keydown.enter="submit"
            />
          </label>
          <div class="modal-foot">
            <button class="btn btn-outlined" @click="editing = false">取消</button>
            <button class="btn btn-primary" :disabled="!isValid || saving" @click="submit">
              {{ saving ? '保存中…' : '保存' }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { Pencil, Target } from 'lucide-vue-next'

const props = defineProps<{
  todayReadTimeMillis: number
  goalMinutes: number
  saving?: boolean
}>()

const emit = defineEmits<{
  (e: 'update-goal', minutes: number): void
}>()

const editing = ref(false)
const draftMinutes = ref(props.goalMinutes)

const todayMinutes = computed(() => Math.floor(props.todayReadTimeMillis / 60_000))
const progress = computed(() =>
  Math.min(1, Math.max(0, props.todayReadTimeMillis / 60_000 / Math.max(1, props.goalMinutes))),
)
const arcLength = Math.PI * 100 // semicircle radius 100
const dashOffset = computed(() => arcLength * (1 - progress.value))

const isValid = computed(
  () => Number.isFinite(draftMinutes.value) && draftMinutes.value >= 1 && draftMinutes.value <= 1440,
)

function openEdit() {
  draftMinutes.value = props.goalMinutes
  editing.value = true
}

function submit() {
  if (!isValid.value) return
  emit('update-goal', Math.round(draftMinutes.value))
  editing.value = false
}
</script>

<style scoped>
.goal-card {
  border-radius: 22px;
  background: var(--md-surface-container-low);
  border: 1px solid var(--md-outline-variant);
  padding: 16px 18px 20px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  transition: border-color 160ms var(--ease-standard);
}

.goal-card:hover {
  border-color: var(--md-primary);
}

.goal-head {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.goal-title-row {
  display: flex;
  align-items: center;
  gap: 9px;
}

.goal-title-row h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
}

.goal-ico {
  color: var(--md-primary);
}

.edit-btn {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: none;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface-variant);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 150ms, color 150ms;
}

.edit-btn:hover {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.semi-wrap {
  position: relative;
  width: min(246px, 100%);
  aspect-ratio: 240 / 132;
  margin-top: 4px;
}

.semi-svg {
  width: 100%;
  height: 100%;
  display: block;
}

.arc-track {
  stroke: var(--md-surface-container-high);
}

.arc-progress {
  stroke: var(--md-primary);
  transition: stroke-dashoffset 520ms var(--ease-standard);
}

.semi-center {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 8px;
  text-align: center;
}

.goal-value {
  font-size: 24px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.goal-value .slash,
.goal-value .target {
  font-size: 18px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
}

.goal-unit {
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
  margin-top: 2px;
}

/* Modal */
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(0, 0, 0, 0.42);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.modal-card {
  width: min(400px, 100%);
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.modal-card h3 {
  margin: 0;
  font-size: 18px;
}

.modal-desc {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--md-on-surface-variant);
}

.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.preset-chip {
  height: 32px;
  padding: 0 12px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  font-size: 12.5px;
  font-weight: 500;
}

.preset-chip.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: var(--md-primary);
}

.field-label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12.5px;
  color: var(--md-on-surface-variant);
}

.modal-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 4px;
}
</style>
