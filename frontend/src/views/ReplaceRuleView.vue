<template>
  <div class="replace-page">
    <SubPageHeader title="替换净化规则" />
    <header class="page-head">
      <div>
        <h1>替换净化规则</h1>
        <p class="subtitle">自动清理章节中的广告词、错别字或多余排版，与 Android Legado 规则格式完全一致</p>
      </div>
      <button class="btn btn-primary" @click="createRule">
        <Plus :size="16" />
        <span>新增规则</span>
      </button>
    </header>

    <div class="replace-grid">
      <!-- Rules list -->
      <section class="rules-pane surface-card">
        <div v-if="rules.length === 0" class="empty-msg">
          暂无替换净化规则，点击右上角新增或通过同步页导入 Legado 备份。
        </div>
        <div v-else class="rule-list">
          <div
            v-for="r in rules"
            :key="r.id"
            class="rule-item"
            :class="{ active: editing.id === r.id }"
            @click="selectRule(r)"
          >
            <div class="rule-main">
              <div class="rule-title">
                <span>{{ r.name || '未命名规则' }}</span>
                <span v-if="r.isRegex" class="tag">正则</span>
              </div>
              <div class="rule-pattern">{{ r.pattern }} → {{ r.replacement || '(删除)' }}</div>
            </div>
            <label class="toggle-wrap" @click.stop>
              <input
                type="checkbox"
                :checked="r.isEnabled"
                @change="toggleEnable(r, ($event.target as HTMLInputElement).checked)"
              />
            </label>
          </div>
        </div>
      </section>

      <!-- Rule editor & live tester -->
      <section class="editor-pane surface-card">
        <h2>{{ editing.id ? '编辑规则' : '新建规则' }}</h2>
        <div class="form-grid">
          <label class="fld">
            <span>规则名称</span>
            <input v-model="editing.name" class="field-input" placeholder="例如：去除求月票广告" />
          </label>
          <label class="fld">
            <span>分组</span>
            <input v-model="editing.group" class="field-input" placeholder="可选" />
          </label>
          <label class="fld full">
            <span>匹配规则（文本或正则）</span>
            <textarea v-model="editing.pattern" class="field-textarea" rows="2" placeholder="输入要匹配的关键词或正则表达式" />
          </label>
          <label class="fld full">
            <span>替换为（留空即删除）</span>
            <textarea v-model="editing.replacement" class="field-textarea" rows="2" />
          </label>
          <label class="fld">
            <span>作用范围（书名或源，留空为全部）</span>
            <input v-model="editing.scope" class="field-input" placeholder="多个用英文逗号隔开" />
          </label>
          <label class="fld">
            <span>排除范围</span>
            <input v-model="editing.excludeScope" class="field-input" placeholder="可选" />
          </label>
        </div>

        <div class="checks">
          <label><input v-model="editing.isEnabled" type="checkbox" /> 启用规则</label>
          <label><input v-model="editing.isRegex" type="checkbox" /> 使用正则表达式</label>
          <label><input v-model="editing.scopeContent" type="checkbox" /> 作用于正文</label>
          <label><input v-model="editing.scopeTitle" type="checkbox" /> 作用于标题</label>
        </div>

        <div class="editor-actions">
          <button class="btn btn-primary" :disabled="saving" @click="saveRule">
            <Save :size="15" />
            <span>{{ saving ? '保存中…' : '保存规则' }}</span>
          </button>
          <button v-if="editing.id" class="btn btn-danger" @click="deleteRule">
            <Trash2 :size="15" />
            <span>删除规则</span>
          </button>
        </div>

        <div class="tester">
          <div class="tester-head">
            <span>实时净化测试</span>
            <button class="btn btn-tonal btn-sm" @click="runTest">测试替换</button>
          </div>
          <textarea
            v-model="testInput"
            class="field-textarea"
            rows="3"
            placeholder="粘贴一段章节文本，点击“测试替换”查看结果…"
          />
          <div v-if="testOutput !== null" class="test-result">
            <div class="res-label">替换后：</div>
            <pre>{{ testOutput }}</pre>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Plus, Save, Trash2 } from 'lucide-vue-next'
import SubPageHeader from '@/components/SubPageHeader.vue'
import { api } from '@/api/client'
import { useToastStore } from '@/stores/toast'
import type { ReplaceRule } from '@/types'

const toast = useToastStore()
const rules = ref<ReplaceRule[]>([])
const saving = ref(false)
const testInput = ref('')
const testOutput = ref<string | null>(null)

function blankRule(): ReplaceRule {
  return {
    id: 0,
    name: '',
    group: '',
    pattern: '',
    replacement: '',
    scope: '',
    scopeTitle: false,
    scopeContent: true,
    excludeScope: '',
    isEnabled: true,
    isRegex: true,
    timeoutMillisecond: 3000,
    order: 0,
  }
}

const editing = reactive<ReplaceRule>(blankRule())

async function loadRules() {
  try {
    const res = await api.getReplaceRules()
    if (res.isSuccess && Array.isArray(res.data)) {
      rules.value = res.data
    }
  } catch {
    // 401 handled globally
  }
}

function selectRule(r: ReplaceRule) {
  Object.assign(editing, { ...blankRule(), ...r })
  testOutput.value = null
}

function createRule() {
  Object.assign(editing, blankRule())
  testOutput.value = null
}

async function saveRule() {
  if (!editing.name.trim() || !editing.pattern) {
    toast.error('请填写规则名称与匹配规则')
    return
  }
  saving.value = true
  try {
    const payload = { ...editing, id: editing.id || Date.now() }
    const res = await api.saveReplaceRule(payload)
    if (res.isSuccess) {
      toast.show('替换规则已保存')
      Object.assign(editing, res.data || payload)
      await loadRules()
    } else {
      toast.error(res.errorMsg || '保存失败')
    }
  } finally {
    saving.value = false
  }
}

async function toggleEnable(r: ReplaceRule, enabled: boolean) {
  const updated = { ...r, isEnabled: enabled }
  const res = await api.saveReplaceRule(updated)
  if (res.isSuccess) {
    r.isEnabled = enabled
    if (editing.id === r.id) editing.isEnabled = enabled
  }
}

async function deleteRule() {
  if (!editing.id) return
  if (!window.confirm(`确定删除规则“${editing.name}”吗？`)) return
  const res = await api.deleteReplaceRule({ ...editing })
  if (res.isSuccess) {
    toast.show('规则已删除')
    createRule()
    await loadRules()
  }
}

async function runTest() {
  if (!editing.pattern) {
    toast.error('请先填写匹配规则')
    return
  }
  const res = await api.testReplaceRule({ ...editing }, testInput.value)
  if (res.isSuccess) {
    testOutput.value = res.data
  } else {
    toast.error(res.errorMsg || '测试失败')
  }
}

onMounted(loadRules)
</script>

<style scoped>
.replace-page {
  max-width: 1240px;
  margin: 0 auto;
  padding: 24px 28px 48px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 22px;
}

.page-head h1 {
  margin: 0 0 6px;
  font-size: 24px;
}

.subtitle {
  margin: 0;
  font-size: 14px;
  color: var(--md-on-surface-variant);
}

.replace-grid {
  display: grid;
  grid-template-columns: 360px 1fr;
  gap: 18px;
}

.rules-pane {
  padding: 14px;
  max-height: 75vh;
  overflow-y: auto;
}

.rule-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rule-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 13px;
  border-radius: 12px;
  cursor: pointer;
}

.rule-item:hover {
  background: var(--md-surface-container-low);
}

.rule-item.active {
  background: var(--md-primary-container);
  color: var(--md-on-primary-container);
}

.rule-main {
  min-width: 0;
  flex: 1;
}

.rule-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
}

.tag {
  font-size: 10.5px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--md-surface-elevated);
  color: var(--md-on-surface);
}

.rule-pattern {
  font-size: 12px;
  font-family: var(--font-mono);
  color: var(--md-on-surface-variant);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-top: 2px;
}

.editor-pane {
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.editor-pane h2 {
  margin: 0;
  font-size: 17px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.fld {
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--md-on-surface-variant);
}

.fld.full {
  grid-column: 1 / -1;
}

.checks {
  display: flex;
  gap: 18px;
  flex-wrap: wrap;
  font-size: 13.5px;
}

.checks label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
}

.editor-actions {
  display: flex;
  gap: 10px;
}

.tester {
  margin-top: 8px;
  padding-top: 16px;
  border-top: 1px solid var(--md-outline-variant);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.tester-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13.5px;
  font-weight: 600;
}

.test-result {
  padding: 12px;
  border-radius: 10px;
  background: var(--md-surface-container-low);
}

.res-label {
  font-size: 12px;
  color: var(--md-on-surface-variant);
  margin-bottom: 4px;
}

.test-result pre {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13.5px;
}

.empty-msg {
  padding: 36px 12px;
  text-align: center;
  font-size: 13.5px;
  color: var(--md-on-surface-variant);
}

.btn-sm {
  min-height: 30px;
  padding: 0 12px;
  font-size: 12.5px;
}

@media (max-width: 900px) {
  .replace-grid {
    grid-template-columns: 1fr;
  }
  .form-grid {
    grid-template-columns: 1fr;
  }
  .replace-page {
    padding: 16px;
  }
}
</style>
