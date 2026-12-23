<template>
  <Teleport to="body">
    <Transition name="drawer-fade">
      <div v-if="visible" class="drawer-backdrop" @click.self="$emit('close')">
        <aside class="settings-drawer" role="dialog" aria-label="阅读排版与主题设置">
          <div class="drawer-head">
            <h3>阅读设置</h3>
            <button class="icon-btn" title="关闭" aria-label="关闭设置" @click="$emit('close')">
              <X :size="19" :stroke-width="1.75" />
            </button>
          </div>

          <div class="drawer-body">
            <!-- 1. Reading Theme Swatches -->
            <section class="setting-section">
              <div class="section-title">护眼主题</div>
              <div class="theme-grid">
                <button
                  v-for="t in themes"
                  :key="t.id"
                  class="theme-swatch"
                  :class="{ active: config.themeId === t.id }"
                  :style="{ background: t.pageBg, color: t.text, borderColor: t.border }"
                  @click="update({ themeId: t.id })"
                >
                  <span class="swatch-sample">文</span>
                  <span class="swatch-name">{{ t.label }}</span>
                </button>
              </div>

              <div class="custom-theme-row">
                <button
                  class="pill-toggle"
                  :class="{ active: config.themeId === 'custom' }"
                  @click="update({ themeId: 'custom' })"
                >
                  自定义配色
                </button>
                <label class="toggle-chip">
                  <input
                    type="checkbox"
                    :checked="config.paperTexture"
                    @change="update({ paperTexture: ($event.target as HTMLInputElement).checked })"
                  />
                  <span>宣纸微纹</span>
                </label>
              </div>

              <div v-if="config.themeId === 'custom'" class="custom-pickers">
                <label>
                  <span>纸面色</span>
                  <input
                    type="color"
                    :value="config.customPageBg"
                    @input="update({ customPageBg: ($event.target as HTMLInputElement).value, customBg: ($event.target as HTMLInputElement).value })"
                  />
                </label>
                <label>
                  <span>正文色</span>
                  <input
                    type="color"
                    :value="config.customText"
                    @input="update({ customText: ($event.target as HTMLInputElement).value })"
                  />
                </label>
                <span class="contrast-badge" :class="{ warn: customContrast < 4.5 }">
                  对比度 {{ customContrast }}:1 {{ customContrast >= 4.5 ? 'AA 合格' : '偏低' }}
                </span>
              </div>
            </section>

            <!-- 2. Layout Mode -->
            <section class="setting-section">
              <div class="section-title">阅读布局</div>
              <div class="segmented">
                <button
                  :class="{ active: config.layoutMode === 'scroll' }"
                  @click="update({ layoutMode: 'scroll' })"
                >
                  <Rows3 :size="16" />
                  <span>单栏滚动</span>
                </button>
                <button
                  :class="{ active: config.layoutMode === 'columns' }"
                  @click="update({ layoutMode: 'columns' })"
                >
                  <Columns2 :size="16" />
                  <span>双栏翻页</span>
                </button>
              </div>
            </section>

            <!-- 3. Fonts (featuring built-in LXGW WenKai Screen!) -->
            <section class="setting-section">
              <div class="section-title">阅读字体</div>
              <div class="font-grid">
                <button
                  v-for="f in BUILTIN_FONTS"
                  :key="f.id"
                  class="font-card"
                  :class="{ active: config.fontId === f.id }"
                  @click="update({ fontId: f.id })"
                >
                  <div class="font-card-top">
                    <span class="font-name">{{ f.label }}</span>
                    <span v-if="f.badge" class="font-badge">{{ f.badge }}</span>
                  </div>
                  <span class="font-preview" :style="{ fontFamily: f.family }">{{ f.preview }}</span>
                </button>

                <button
                  v-for="cf in customFonts"
                  :key="cf.fileName"
                  class="font-card"
                  :class="{ active: config.fontId === `server:${cf.name}` }"
                  @click="update({ fontId: `server:${cf.name}` })"
                >
                  <div class="font-card-top">
                    <span class="font-name">{{ cf.name }}</span>
                    <span class="font-badge">自定义</span>
                  </div>
                  <span class="font-preview" :style="{ fontFamily: `'${cf.name}', serif` }">
                    清风不识字，何故乱翻书
                  </span>
                </button>
              </div>
            </section>

            <!-- 4. Typography Sliders -->
            <section class="setting-section">
              <div class="section-title">版式微调</div>

              <div class="slider-row">
                <span>字号</span>
                <div class="stepper">
                  <button @click="update({ fontSize: Math.max(14, config.fontSize - 1) })">A-</button>
                  <span class="val">{{ config.fontSize }}px</span>
                  <button @click="update({ fontSize: Math.min(32, config.fontSize + 1) })">A+</button>
                </div>
              </div>

              <label class="range-row">
                <div class="range-head">
                  <span>行高</span>
                  <span class="val">{{ config.lineHeight.toFixed(2) }}</span>
                </div>
                <input
                  type="range"
                  min="1.4"
                  max="2.4"
                  step="0.05"
                  :value="config.lineHeight"
                  @input="update({ lineHeight: Number(($event.target as HTMLInputElement).value) })"
                />
              </label>

              <label class="range-row">
                <div class="range-head">
                  <span>段间距</span>
                  <span class="val">{{ config.paragraphSpacing.toFixed(2) }}em</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="2.0"
                  step="0.05"
                  :value="config.paragraphSpacing"
                  @input="update({ paragraphSpacing: Number(($event.target as HTMLInputElement).value) })"
                />
              </label>

              <label class="range-row">
                <div class="range-head">
                  <span>字间距</span>
                  <span class="val">{{ config.letterSpacing.toFixed(2) }}em</span>
                </div>
                <input
                  type="range"
                  min="0"
                  max="0.15"
                  step="0.01"
                  :value="config.letterSpacing"
                  @input="update({ letterSpacing: Number(($event.target as HTMLInputElement).value) })"
                />
              </label>

              <label v-if="config.layoutMode === 'scroll'" class="range-row">
                <div class="range-head">
                  <span>版面宽度</span>
                  <span class="val">{{ config.readWidth }}px</span>
                </div>
                <input
                  type="range"
                  min="600"
                  max="1100"
                  step="20"
                  :value="config.readWidth"
                  @input="update({ readWidth: Number(($event.target as HTMLInputElement).value) })"
                />
              </label>
            </section>

            <!-- 5. Reading Preferences -->
            <section class="setting-section">
              <div class="section-title">阅读体验</div>
              <div class="switch-list">
                <label class="switch-row">
                  <span>段首缩进两字（2em）</span>
                  <input
                    type="checkbox"
                    :checked="config.indent"
                    @change="update({ indent: ($event.target as HTMLInputElement).checked })"
                  />
                </label>
                <label class="switch-row">
                  <span>中文两端对齐</span>
                  <input
                    type="checkbox"
                    :checked="config.justify"
                    @change="update({ justify: ($event.target as HTMLInputElement).checked })"
                  />
                </label>
                <label class="switch-row">
                  <span>单栏滚动到底自动续加载下一章</span>
                  <input
                    type="checkbox"
                    :checked="config.infiniteLoading"
                    @change="update({ infiniteLoading: ($event.target as HTMLInputElement).checked })"
                  />
                </label>
                <label class="switch-row">
                  <span>显示极简页眉与页脚状态</span>
                  <input
                    type="checkbox"
                    :checked="config.showHeaderFooter"
                    @change="update({ showHeaderFooter: ($event.target as HTMLInputElement).checked })"
                  />
                </label>
              </div>
            </section>

            <!-- 6. Auto-scroll -->
            <section v-if="config.layoutMode === 'scroll'" class="setting-section">
              <div class="section-title">自动滚屏阅读</div>
              <label class="switch-row">
                <span>开启自动翻页滚动</span>
                <input
                  type="checkbox"
                  :checked="config.autoPage"
                  @change="update({ autoPage: ($event.target as HTMLInputElement).checked })"
                />
              </label>
              <label v-if="config.autoPage" class="range-row">
                <div class="range-head">
                  <span>每屏耗时</span>
                  <span class="val">{{ config.autoPageSpeed }} 秒</span>
                </div>
                <input
                  type="range"
                  min="3"
                  max="45"
                  step="1"
                  :value="config.autoPageSpeed"
                  @input="update({ autoPageSpeed: Number(($event.target as HTMLInputElement).value) })"
                />
              </label>
            </section>
          </div>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Columns2, Rows3, X } from 'lucide-vue-next'
import type { ReaderThemeId, WebReadConfig } from '@/types'
import { useReaderStore } from '@/stores/reader'
import { BUILTIN_FONTS } from '@/utils/fontLoader'
import { contrastRatio } from '@/utils/monetColor'

defineProps<{ visible: boolean }>()
defineEmits<{ (e: 'close'): void }>()

const store = useReaderStore()
const config = computed(() => store.config)
const customFonts = computed(() => store.customFonts)

const themes: { id: ReaderThemeId; label: string; pageBg: string; text: string; border: string }[] = [
  { id: 'paper', label: '宣纸白', pageBg: '#FFFFFF', text: '#1F2328', border: '#D8DCE0' },
  { id: 'parchment', label: '古籍米', pageBg: '#F6F2E8', text: '#2C261E', border: '#DDD4C0' },
  { id: 'celadon', label: '竹韵青', pageBg: '#ECF3ED', text: '#1E2D24', border: '#C9DCCD' },
  { id: 'mist', label: '淡云灰', pageBg: '#EFF1F4', text: '#22262C', border: '#D4D9E0' },
  { id: 'charcoal', label: '松烟夜', pageBg: '#1B1E22', text: '#C7CCD4', border: '#31363D' },
  { id: 'oled', label: '墨玉黑', pageBg: '#0A0A0A', text: '#9CA3AF', border: '#27272A' },
]

const customContrast = computed(() =>
  contrastRatio(config.value.customPageBg, config.value.customText),
)

function update(patch: Partial<WebReadConfig>) {
  store.updateConfig(patch)
}
</script>

<style scoped>
.drawer-backdrop {
  position: fixed;
  inset: 0;
  z-index: 900;
  background: rgba(0, 0, 0, 0.34);
  backdrop-filter: blur(3px);
  display: flex;
  justify-content: flex-end;
}

.settings-drawer {
  width: min(390px, 92vw);
  height: 100%;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  border-left: 1px solid var(--md-outline-variant);
  display: flex;
  flex-direction: column;
  box-shadow: -12px 0 36px rgba(0, 0, 0, 0.16);
}

.drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 14px 12px 22px;
  border-bottom: 1px solid var(--md-outline-variant);
}

.drawer-head h3 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}

.drawer-body {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px 32px;
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.setting-section {
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.section-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--md-on-surface-variant);
}

.theme-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 9px;
}

.theme-swatch {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 10px 6px;
  border-radius: 12px;
  border: 1.5px solid;
  transition: transform 140ms var(--ease-standard), box-shadow 140ms var(--ease-standard);
}

.theme-swatch.active {
  box-shadow: 0 0 0 2px var(--md-primary);
  transform: translateY(-1px);
}

.swatch-sample {
  font-family: 'LXGW WenKai Screen', 'Source Han Serif SC', serif;
  font-size: 18px;
  font-weight: 600;
}

.swatch-name {
  font-size: 11.5px;
  opacity: 0.85;
}

.custom-theme-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.pill-toggle {
  padding: 6px 13px;
  border-radius: var(--radius-pill);
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  font-size: 12.5px;
}

.pill-toggle.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
  border-color: var(--md-primary);
}

.toggle-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--md-on-surface-variant);
  cursor: pointer;
}

.custom-pickers {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 12px;
  border-radius: 12px;
  background: var(--md-surface-container-low);
  font-size: 12.5px;
}

.custom-pickers label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.custom-pickers input[type='color'] {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  cursor: pointer;
}

.contrast-badge {
  margin-left: auto;
  font-size: 11.5px;
  padding: 3px 8px;
  border-radius: 999px;
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.contrast-badge.warn {
  background: var(--md-danger-bg);
  color: var(--md-danger);
}

.segmented {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  padding: 4px;
  border-radius: var(--radius-md);
  background: var(--md-surface-container-low);
}

.segmented button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 36px;
  border: none;
  border-radius: 10px;
  background: transparent;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.segmented button.active {
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
}

.font-grid {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.font-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  text-align: left;
  padding: 10px 13px;
  border-radius: 12px;
  border: 1px solid var(--md-outline-variant);
  background: var(--md-surface-container-low);
  transition: border-color 140ms, background-color 140ms;
}

.font-card.active {
  border-color: var(--md-primary);
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.font-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.font-name {
  font-size: 13.5px;
  font-weight: 600;
}

.font-badge {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--md-primary);
  color: var(--md-on-primary);
}

.font-preview {
  font-size: 14px;
  opacity: 0.85;
}

.slider-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13.5px;
}

.stepper {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  background: var(--md-surface-container-low);
  padding: 3px;
  border-radius: var(--radius-pill);
}

.stepper button {
  width: 34px;
  height: 30px;
  border-radius: var(--radius-pill);
  border: none;
  background: var(--md-surface-elevated);
  font-weight: 600;
}

.range-row {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 13.5px;
}

.range-head {
  display: flex;
  justify-content: space-between;
}

.val {
  font-variant-numeric: tabular-nums;
  font-size: 13px;
  color: var(--md-on-surface-variant);
}

input[type='range'] {
  width: 100%;
  accent-color: var(--md-primary);
}

.switch-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13.5px;
  cursor: pointer;
}

.switch-row input[type='checkbox'] {
  width: 18px;
  height: 18px;
  accent-color: var(--md-primary);
}

.drawer-fade-enter-active,
.drawer-fade-leave-active {
  transition: opacity 200ms var(--ease-standard);
}
.drawer-fade-enter-from,
.drawer-fade-leave-to {
  opacity: 0;
}
</style>
