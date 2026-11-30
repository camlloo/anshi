<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span><span class="live">药箱</span></div>
  <div class="page-body">
    <div class="page-head"><h2>药箱 · {{ elderName }}</h2><button class="btn small" @click="$router.push('/app/wizard')">＋ 建档</button></div>
    <div class="error-tip" v-if="error">{{ error }}</div>

    <div class="g-sub" style="margin:0 2px 10px;font-weight:800">在服（{{ activeMeds.length }}）</div>
    <div class="card" v-for="m in activeMeds" :key="m.id">
      <div class="row1">
        <span style="font-size:17px;font-weight:800">{{ m.name }}</span><span class="badge taken">在服</span>
      </div>
      <div class="g-sub" style="margin-top:4px">{{ m.spec || '规格未填' }} · {{ m.source === 'SCAN' ? '拍照建档' : '手动建档' }}</div>
      <div class="g-sub" v-if="planSummary(m.id)" style="white-space:pre-line">{{ planSummary(m.id) }}</div>
      <div class="g-actions">
        <button class="btn ghost small" @click="openChange(m)">变更方案</button>
        <button class="btn ghost-gray small" @click="openStop(m)">停药</button>
      </div>
    </div>
    <div class="empty-tip" v-if="activeMeds.length === 0">还没有在服药品 · 点右上角「＋ 建档」</div>

    <div class="g-sub" style="margin:18px 2px 10px;font-weight:800">已停用（{{ stoppedMeds.length }}）</div>
    <div class="card" v-for="m in stoppedMeds" :key="m.id" style="background:var(--skip-soft);box-shadow:none">
      <div class="row1">
        <span style="font-size:17px;font-weight:800;color:var(--skip)">{{ m.name }}</span><span class="badge skipped">已停用</span>
      </div>
      <div class="g-sub" style="margin-top:4px">{{ m.spec || '规格未填' }}</div>
    </div>
  </div>
  <TabBar active="cabinet" />

  <!-- 变更方案弹层 -->
  <div class="overlay" v-if="changeTarget" @click.self="changeTarget = null">
    <div class="sheet">
      <h3>变更方案 · {{ changeTarget.name }}</h3>
      <div class="desc">变更后生成新版本，旧版本的待服记录会取消并留痕，新版本从今天起重新展开 14 天。</div>
      <div class="error-tip" v-if="changeError">{{ changeError }}</div>
      <div class="g-field"><label>服药时间</label>
        <div class="seg">
          <button v-for="opt in timeOptions" :key="opt.key" :class="{ sel: changeTime === opt.key }" @click="changeTime = opt.key">{{ opt.label }}</button>
        </div>
      </div>
      <div class="g-field"><label>变更原因</label><div class="val"><input v-model="changeReason"></div></div>
      <button class="btn" :disabled="busy" @click="submitChange">确认变更</button>
      <button class="btn ghost-gray" @click="changeTarget = null">取消</button>
    </div>
  </div>

  <!-- 停药弹层 -->
  <div class="overlay" v-if="stopTarget" @click.self="stopTarget = null">
    <div class="sheet">
      <h3>停药 · {{ stopTarget.name }}</h3>
      <div class="desc">停药后方案立即失效，未来的待服记录将全部取消并留痕；历史记录永不改动。</div>
      <div class="error-tip" v-if="stopError">{{ stopError }}</div>
      <div class="g-field"><label>停药原因（必填）</label><div class="val"><input v-model="stopReason"></div></div>
      <button class="btn danger" :disabled="!stopReason.trim() || busy" @click="submitStop">确认停药</button>
      <button class="btn ghost-gray" @click="stopTarget = null">取消</button>
    </div>
  </div>

  <div id="toast" v-if="toast" style="position:fixed;left:50%;bottom:36px;transform:translateX(-50%);background:#fff;color:var(--ink);padding:14px 22px;border-radius:16px;font-size:13px;font-weight:700;z-index:99;max-width:420px;box-shadow:0 16px 40px rgba(0,0,0,.3)">{{ toast }}</div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../../api/client'
import { useAuthStore } from '../../stores/auth'
import TabBar from '../../components/TabBar.vue'

const auth = useAuthStore()
const meds = ref([])
const plansByMed = ref({})
const elderName = ref('')
const error = ref('')
const toast = ref('')

const changeTarget = ref(null)
const changeTime = ref('after_breakfast_30')
const changeReason = ref('')
const changeError = ref('')
const stopTarget = ref(null)
const stopReason = ref('')
const stopError = ref('')
const busy = ref(false)

const timeOptions = [
  { key: 'after_breakfast_30', label: '早餐后 30 分钟', time: { slot: 'after_breakfast', offset_min: 30 } },
  { key: 'after_lunch', label: '午餐后', time: { slot: 'after_lunch' } },
  { key: 'after_dinner', label: '晚餐后', time: { slot: 'after_dinner' } },
  { key: 'bedtime', label: '睡前', time: { slot: 'bedtime' } },
  { key: 'fixed_0900', label: '固定 09:00', time: { slot: 'fixed', time: '09:00' } },
]

const activeMeds = computed(() => meds.value.filter(m => m.status === 'ACTIVE'))
const stoppedMeds = computed(() => meds.value.filter(m => m.status !== 'ACTIVE'))

function specOf(medId) {
  const plans = plansByMed.value[medId] || []
  const active = plans.find(p => p.status === 'ACTIVE') || plans[0]
  return active ? active.spec : null
}
function planSummary(medId) {
  const spec = specOf(medId)
  if (!spec) return ''
  const plans = plansByMed.value[medId] || []
  const active = plans.find(p => p.status === 'ACTIVE') || plans[0]
  const timeText = spec.times?.[0]
    ? (spec.times[0].slot === 'fixed' ? '固定 ' + spec.times[0].fixedTime : slotLabel(spec.times[0].slot, spec.times[0].offsetMin))
    : ''
  const freqText = spec.freq.type === 'DAILY' ? '每天' : spec.freq.type === 'WEEKLY' ? '每周' + (spec.freq.days || []).length + '天' : spec.freq.type
  const policyText = { SKIP: '漏了就跳过', TAKE_ASAP: '240 分钟内可补服', HALVE_NOTICE: '是否补服请咨询医生' }[spec.missPolicy] || ''
  return `${freqText} ${timeText} · ${policyText}\n方案 v${active.version} · ${active.status === 'ACTIVE' ? '生效中' : active.status}`
}
function slotLabel(slot, offsetMin) {
  const base = { at_breakfast: '早餐时', before_breakfast: '早餐前', after_breakfast: '早餐后', at_lunch: '午餐时', before_lunch: '午餐前', after_lunch: '午餐后', at_dinner: '晚餐时', before_dinner: '晚餐前', after_dinner: '晚餐后', bedtime: '睡前' }[slot] || slot
  const suffix = slot.startsWith('after') && offsetMin ? ` ${offsetMin} 分钟` : ''
  return base + suffix
}

function openChange(m) {
  changeTarget.value = m
  changeError.value = ''
  const spec = specOf(m.id)
  const t = spec?.times?.[0]
  changeTime.value = t?.slot === 'fixed' ? 'fixed_0900'
    : t?.slot === 'after_breakfast' ? 'after_breakfast_30'
    : t?.slot || 'after_breakfast_30'
  loadPlans(m)
}
function openStop(m) {
  stopTarget.value = m
  stopReason.value = ''
  stopError.value = ''
  loadPlans(m)
}

async function loadPlans(m) {
  plansByMed.value[m.id] = await api(`/medications/${m.id}/plans`)
}

function newSpecFor(medId, timeOpt) {
  const spec = JSON.parse(JSON.stringify(specOf(medId) || {}))
  spec.times = [timeOpt]
  return spec
}

async function submitChange() {
  changeError.value = ''
  busy.value = true
  try {
    const plans = plansByMed.value[changeTarget.value.id] || []
    const active = plans.find(p => p.status === 'ACTIVE')
    if (!active) throw { msg: '该药品没有生效中的方案' }
    const timeOpt = timeOptions.find(o => o.key === changeTime.value)
    const result = await api(`/plans/${active.id}`, {
      method: 'PUT',
      body: { spec: JSON.stringify(newSpecFor(changeTarget.value.id, timeOpt.time)), reason: changeReason.value || '方案变更' },
    })
    changeTarget.value = null
    toast.value = `方案已变更：v${result.version} 生成，旧的 ${result.cancelledDoses} 条待服已取消并留痕，新的 ${result.expandedDoses} 条已展开`
    setTimeout(() => { toast.value = '' }, 3000)
    await load()
  } catch (e) {
    changeError.value = (e.code === 2101 ? '方案校验失败：' : '') + (e.msg || '变更失败')
  } finally {
    busy.value = false
  }
}

async function submitStop() {
  stopError.value = ''
  busy.value = true
  try {
    const plans = plansByMed.value[stopTarget.value.id] || []
    const active = plans.find(p => p.status === 'ACTIVE')
    if (!active) throw { msg: '该药品没有生效中的方案' }
    await api(`/plans/${active.id}/stop`, { method: 'POST', body: { reason: stopReason.value } })
    stopTarget.value = null
    await load()
  } catch (e) {
    stopError.value = e.msg || '停药失败'
  } finally {
    busy.value = false
  }
}

async function load() {
  const elders = await api('/elders')
  if (!elders.length) return
  elderName.value = elders[0].name
  meds.value = await api('/medications?elderId=' + elders[0].id)
  for (const m of meds.value) plansByMed.value[m.id] = await api(`/medications/${m.id}/plans`)
}

onMounted(load)
</script>
