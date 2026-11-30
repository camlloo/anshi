<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span><span class="live">建档</span></div>
  <div class="wizard-body">
    <div class="wizard">
      <!-- STEP 1 方式选择 -->
      <template v-if="step === 1">
        <div class="w-head"><div class="w-steps">STEP 1 / 4</div><div class="w-title">给谁建档？</div></div>
        <div class="w-body">
          <div class="g-field"><label>长辈</label>
            <div class="val">
              <select v-model="elderId">
                <option v-for="e in elders" :key="e.id" :value="e.id">{{ e.name }}</option>
              </select>
            </div>
          </div>
          <div class="choice-grid">
            <button :class="{ sel: way === 'photo' }" @click="way = 'photo'">📷 拍药盒<br><small>AI 识别生成草稿，你来确认</small></button>
            <button :class="{ sel: way === 'manual' }" @click="way = 'manual'">✎ 手动填写<br><small>直接录入药品信息</small></button>
          </div>
          <div class="g-sub" style="margin-top:16px">拍照识别只是草稿：药品名、规格、吃法都可以改，确认后才算建档。</div>
          <div class="g-field" v-if="way === 'photo'" style="margin-top:16px">
            <label>药盒照片</label>
            <div class="val"><input type="file" accept="image/*" @change="onFile"></div>
          </div>
          <div class="g-field"><label>药品名</label><div class="val"><input v-model.trim="form.name" placeholder="如 苯磺酸氨氯地平片"></div></div>
          <div class="g-field"><label>规格</label><div class="val"><input v-model.trim="form.spec" placeholder="如 5mg×14片/盒（可空）"></div></div>
        </div>
        <div class="w-foot">
          <button class="btn ghost-gray" @click="$router.back()">取消</button>
          <button class="btn" :disabled="!elderId || !form.name || busy" @click="nextFrom1">下一步</button>
        </div>
      </template>

      <!-- STEP 2 加载 / 草稿确认 -->
      <template v-if="step === 2">
        <div class="w-head"><div class="w-steps">STEP 2 / 4 · AI 草稿，请核对</div><div class="w-title">安排怎么吃？</div></div>
        <div class="w-body">
          <div class="w-loading" v-if="parsing">
            <div class="orb"></div>
            <div class="phrase">识别中，大约需要几秒钟……</div>
            <div class="sub">解析失败会转入手动填写，不会丢失进度</div>
          </div>
          <template v-else>
            <div class="error-tip" v-if="stepError">{{ stepError }}</div>
            <div class="result-banner" v-if="draftId">📷 照片解析完成 · {{ form.name }}，请逐项核对后再提交</div>
            <div class="g-field"><label>怎么吃 · 频次</label>
              <div class="seg">
                <button :class="{ sel: freq === 'DAILY' }" @click="freq = 'DAILY'">每天一次</button>
                <button :class="{ sel: freq === 'EVERY_N_DAYS' }" @click="freq = 'EVERY_N_DAYS'">隔天一次</button>
              </div>
            </div>
            <div class="g-field"><label>什么时间</label>
              <div class="seg">
                <button v-for="opt in timeOptions" :key="opt.key" :class="{ sel: timeKey === opt.key }" @click="timeKey = opt.key">{{ opt.label }}</button>
                <button :class="{ sel: timeKey === 'fixed' }" @click="timeKey = 'fixed'">固定时刻</button>
              </div>
              <div class="val" v-if="timeKey === 'fixed'" style="margin-top:10px"><input v-model="fixedTime" placeholder="如 09:00"></div>
            </div>
            <div class="g-field"><label>剂量展示文本</label><div class="val"><input v-model.trim="form.doseText"></div></div>
            <div class="g-field"><label>漏服了怎么办</label>
              <div class="seg">
                <button :class="{ sel: missPolicy === 'TAKE_ASAP' }" @click="missPolicy = 'TAKE_ASAP'">窗口内补服（240 分钟）</button>
                <button :class="{ sel: missPolicy === 'SKIP' }" @click="missPolicy = 'SKIP'">漏了就跳过</button>
                <button :class="{ sel: missPolicy === 'HALVE_NOTICE' }" @click="missPolicy = 'HALVE_NOTICE'">先问医生再决定</button>
              </div>
            </div>
            <div class="g-sub">这些选择来自预设规则，不会自动生成医疗建议。</div>
          </template>
        </div>
        <div class="w-foot" v-if="!parsing">
          <button class="btn ghost-gray" @click="step = 1">上一步</button>
          <button class="btn" :disabled="busy" @click="submitMedication(false)">提交建档</button>
        </div>
      </template>

      <!-- STEP 3 黄卡 -->
      <template v-if="step === 3">
        <div class="w-head"><div class="w-steps">STEP 3 / 4 · 配伍提示</div><div class="w-title">发现 {{ warnings.length }} 条需要注意的相互作用</div></div>
        <div class="w-body">
          <div class="yellow-card" v-for="(w, i) in warnings" :key="i" :class="{ danger: w.severity === 'DANGER' }">
            <div class="yc-head">⚠ {{ w.severity === 'DANGER' ? '相互作用 · 需要重视' : '相互作用 · 需注意' }}</div>
            <div class="yc-rule">{{ w.rule }}</div>
            <div class="yc-advice">{{ w.advice }}</div>
          </div>
          <div class="g-sub">以上提示来自手写规则库的演示数据，不构成医疗建议；是否继续建档由你和医生决定。</div>
          <div class="w-check"><input type="checkbox" v-model="confirmed" id="ck"><label for="ck">我已知晓以上提示，仍要继续建档（将记录到家庭消息中心留痕）</label></div>
        </div>
        <div class="w-foot">
          <button class="btn ghost-gray" @click="step = 2">返回修改</button>
          <button class="btn" :disabled="!confirmed || busy" @click="submitMedication(true)">仍要建档</button>
        </div>
      </template>

      <!-- STEP 4 成功 -->
      <template v-if="step === 4">
        <div class="w-head"><div class="w-steps">STEP 4 / 4</div><div class="w-title">建档完成</div></div>
        <div class="w-body">
          <div class="w-done">
            <div class="mark">✓</div>
            <h3>{{ form.name }} 已生效</h3>
            <p>{{ planSummaryText }}</p>
            <div class="stat">
              <div><b>1</b>药品</div>
              <div><b>v{{ planVersion }}</b>方案版本</div>
              <div><b>{{ expanded }} 天</b>已展开</div>
            </div>
            <div class="g-sub" style="margin-top:18px">长辈的服药卡和家人的今日页会立即出现这条药。之后在「药箱」里可以变更或停药。</div>
          </div>
        </div>
        <div class="w-foot"><button class="btn" @click="reset">再建一颗</button></div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '../../api/client'
import TabBar from '../../components/TabBar.vue'

const router = useRouter()
const step = ref(1)
const elders = ref([])
const elderId = ref(null)
const way = ref('photo')
const photoFile = ref(null)
const draftId = ref('')
const parsing = ref(false)
const busy = ref(false)
const stepError = ref('')
const warnings = ref([])
const confirmed = ref(false)
const freq = ref('DAILY')
const timeKey = ref('after_breakfast_30')
const fixedTime = ref('09:00')
const missPolicy = ref('TAKE_ASAP')
const planVersion = ref(1)
const expanded = ref(0)
const planId = ref(null)

const form = reactive({ name: '', spec: '', doseText: '1 片' })
const planSummaryText = ref('')

const timeOptions = [
  { key: 'after_breakfast_30', label: '早餐后 30 分钟', time: { slot: 'after_breakfast', offset_min: 30 } },
  { key: 'after_lunch', label: '午餐后', time: { slot: 'after_lunch' } },
  { key: 'after_dinner', label: '晚餐后', time: { slot: 'after_dinner' } },
  { key: 'bedtime', label: '睡前', time: { slot: 'bedtime' } },
]

function onFile(e) {
  photoFile.value = e.target.files[0] || null
}

function buildSpec() {
  const timeOpt = timeOptions.find(o => o.key === timeKey.value)
  const times = timeKey.value === 'fixed'
    ? [{ slot: 'fixed', time: fixedTime.value }]
    : [timeOpt.time]
  return {
    freq: freq.value === 'EVERY_N_DAYS' ? { type: 'EVERY_N_DAYS', n: 2 } : { type: 'DAILY' },
    times,
    course: { days: 30 },
    missPolicy: missPolicy.value,
    doseText: form.doseText || form.name,
  }
}

async function nextFrom1() {
  stepError.value = ''
  parsing.value = false
  // 拍照模式：先解析草稿（失败降级手动，不阻塞）
  if (way.value === 'photo' && photoFile.value) {
    step.value = 2
    parsing.value = true
    try {
      const fd = new FormData()
      fd.append('image', photoFile.value)
      const d = await api('/intake/draft', { method: 'POST', body: fd })
      draftId.value = d.draftId
      form.name = form.name || d.draft.name
      form.spec = form.spec || d.draft.spec
      form.doseText = d.draft.doseText || form.doseText
    } catch (e) {
      stepError.value = e.msg + '，已转入手动填写'
      draftId.value = ''
    }
    parsing.value = false
    return
  }
  step.value = 2
}

async function submitMedication(confirmedWarnings = false) {
  stepError.value = ''
  busy.value = true
  try {
    const medBody = { draftId: draftId.value || undefined, name: form.name, spec: form.spec, confirmWarnings: confirmedWarnings }
    const medResult = await api(`/elders/${elderId.value}/medications`, { method: 'POST', body: medBody })
    draftId.value = '' // 草稿一次性，确认即销毁

    // 方案生效（2101/2102 由后端拦截，错误显示在当前步）
    const planResult = await api(`/medications/${medResult.medicationId}/plans`, {
      method: 'POST',
      body: { spec: JSON.stringify(buildSpec()) },
    })
    planId.value = planResult.planId
    planVersion.value = planResult.version
    expanded.value = planResult.expandedDoses
    planSummaryText.value = buildSpecSummary()
    step.value = 4
  } catch (e) {
    if (e.code === 2103) {
      warnings.value = e.data?.warnings || []
      confirmed.value = false
      step.value = 3
    } else {
      stepError.value = (e.code === 2101 ? '方案校验失败：' : e.code === 2102 ? '' : '') + e.msg
      if (e.code === 2102) stepError.value += '（该方案未来 14 天一颗药都不会生成）'
    }
  } finally {
    busy.value = false
  }
}

function buildSpecSummary() {
  const spec = buildSpec()
  const t = spec.times[0]
  const timeText = t.slot === 'fixed' ? '固定 ' + t.time : slotLabel(t.slot, t.offsetMin)
  const policyText = { SKIP: '漏了就跳过', TAKE_ASAP: '漏了 240 分钟内可补服', HALVE_NOTICE: '是否补服请咨询医生' }[spec.missPolicy]
  return `每天 ${timeText} · ${policyText}`
}
function slotLabel(slot, offsetMin) {
  const base = { at_breakfast: '早餐时', before_breakfast: '早餐前', after_breakfast: '早餐后', at_lunch: '午餐时', before_lunch: '午餐前', after_lunch: '午餐后', at_dinner: '晚餐时', before_dinner: '晚餐前', after_dinner: '晚餐后', bedtime: '睡前' }[slot] || slot
  return base + (slot.startsWith('after') && offsetMin ? ` ${offsetMin} 分钟` : '')
}

function reset() {
  step.value = 1
  form.name = ''; form.spec = ''; form.doseText = '1 片'
  draftId.value = ''; warnings.value = []; confirmed.value = false
}

import { onMounted } from 'vue'
onMounted(async () => {
  elders.value = await api('/elders')
  if (elders.value.length) elderId.value = elders.value[0].id
})
</script>

<style scoped>
.wizard {
  margin: 16px auto; width: calc(100% - 32px); flex: 1; background: var(--bg);
  border-radius: 28px; overflow: hidden; display: flex; flex-direction: column;
  box-shadow: var(--shadow-card);
}
.w-head { padding: 22px 22px 12px; background: #fff; border-bottom: 1px solid var(--line); }
.w-steps { font-size: 12px; font-weight: 800; color: var(--primary); letter-spacing: 1px; }
.w-title { font-size: 22px; font-weight: 800; margin-top: 4px; }
.w-body { flex: 1; overflow-y: auto; padding: 18px; }
.w-foot { padding: 14px 18px 24px; background: #fff; border-top: 1px solid var(--line); display: flex; gap: 10px; }
.w-foot .btn { flex: 1; padding: 14px 20px; }
.choice-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
.choice-grid button {
  height: 120px; border: 2px solid var(--line); background: #fff; border-radius: 24px;
  font-size: 18px; font-weight: 800; cursor: pointer; font-family: inherit; color: var(--ink);
  transition: border-color 200ms, background 200ms; box-shadow: var(--shadow-card);
}
.choice-grid button:hover { border-color: var(--primary); }
.choice-grid button small { display: block; font-size: 12px; font-weight: 600; color: var(--sub); margin-top: 8px; }
.choice-grid button.sel { border-color: var(--primary); background: var(--primary-soft); }
.w-body select { font-family: inherit; font-weight: 600; }
.yellow-card { background: var(--warn-soft); border: 2px solid #EFD9AC; border-radius: 20px; padding: 16px 18px; margin-bottom: 14px; }
.yellow-card.danger { background: var(--miss-soft); border-color: #F0C4BC; }
.yellow-card .yc-head { font-size: 13px; font-weight: 800; color: var(--warn); }
.yellow-card.danger .yc-head { color: var(--miss); }
.yellow-card .yc-rule { font-size: 17px; font-weight: 800; margin-top: 8px; }
.yellow-card .yc-advice { font-size: 13px; color: var(--sub); margin-top: 6px; line-height: 1.7; font-weight: 600; }
.w-check { display: flex; gap: 10px; align-items: flex-start; margin-bottom: 12px; }
.w-check input { margin-top: 3px; accent-color: var(--primary); width: 18px; height: 18px; }
.w-check label { font-size: 13px; line-height: 1.7; color: var(--ink); font-weight: 600; }
.w-done { text-align: center; padding: 36px 10px; }
.w-done .mark {
  width: 96px; height: 96px; margin: 0 auto 20px; border-radius: 50%;
  background: linear-gradient(180deg, #57B27E, var(--ok)); color: #fff;
  font-size: 48px; display: flex; align-items: center; justify-content: center; font-weight: 900;
  box-shadow: 0 12px 28px rgba(76, 158, 111, 0.4); animation: pop 420ms cubic-bezier(0.34, 1.56, 0.64, 1);
}
@keyframes pop { from { transform: scale(0.4); opacity: 0; } to { transform: scale(1); opacity: 1; } }
.w-done h3 { font-size: 22px; font-weight: 800; }
.w-done p { font-size: 14px; color: var(--sub); margin-top: 10px; line-height: 1.7; font-weight: 600; }
.w-done .stat { display: flex; justify-content: center; gap: 24px; margin-top: 22px; }
.w-done .stat div {
  font-size: 12px; font-weight: 700; color: var(--sub); background: #fff;
  border-radius: 16px; padding: 12px 18px; box-shadow: var(--shadow-card);
}
.w-done .stat b { display: block; font-size: 24px; color: var(--primary-deep); font-variant-numeric: tabular-nums; margin-bottom: 2px; }
.w-loading { text-align: center; padding: 76px 8px; }
.w-loading .orb {
  width: 84px; height: 84px; margin: 0 auto 24px; border-radius: 50%;
  background: linear-gradient(180deg, #F08A4B, var(--primary));
  animation: pulse 1.4s ease-in-out infinite; box-shadow: var(--shadow-btn);
}
@keyframes pulse { 50% { transform: scale(0.88); opacity: 0.75; } }
.w-loading .phrase { font-size: 20px; font-weight: 800; }
.w-loading .sub { font-size: 13px; font-weight: 600; color: var(--sub); margin-top: 12px; line-height: 1.7; }
.result-banner {
  background: var(--primary-soft); color: var(--primary-deep);
  font-size: 13px; font-weight: 700; border-radius: 14px; padding: 12px 14px; margin-bottom: 16px; line-height: 1.6;
}
.wizard-body { flex: 1; overflow: hidden; display: flex; }
</style>
