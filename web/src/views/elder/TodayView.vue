<template>
  <div class="e-statusbar">
    <div class="clock">{{ nowText }}</div>
    <div class="date">{{ dateText }}</div>
  </div>
  <div class="e-header">
    <div class="who">你好<small>今天还有 {{ pendingCount }} 次药</small></div>
    <div class="e-progress"><i :style="{ width: progressPct + '%' }"></i></div>
    <div class="e-progress-text">已服 {{ takenCount }} / 共 {{ doses.length }}</div>
    <div class="error-tip" v-if="loadError" style="margin-top:10px">{{ loadError }}</div>
  </div>
  <div class="e-list">
    <div class="e-card" v-for="d in doses" :key="d.id"
         :class="{ done: d.status === 'TAKEN', missed: d.status === 'MISSED', upcoming: d.status !== 'TAKEN' && d.id !== nowCardId }">
      <span class="timebadge">{{ fmtTime(d.plannedAt) }}</span>
      <span class="mark" v-if="d.status === 'TAKEN'">✓</span>
      <span class="mark missed-mark" v-if="d.status === 'MISSED'">!</span>
      <div class="slot">{{ slotName(d.plannedAt) }}</div>
      <div class="name">{{ doseName(d) }}</div>
      <div class="dose">{{ d.doseText }}</div>
      <div class="policy">{{ policyText(d) }}</div>
      <button class="e-take" v-if="d.status === 'PENDING' && nowCardId === d.id" @click="take(d)">已 服 用</button>
      <button class="e-skip" v-if="d.status === 'PENDING' && nowCardId === d.id" @click="skipTarget = d">这顿先不吃，跳过</button>
      <div class="policy" v-if="d.status === 'PENDING' && nowCardId !== d.id" style="width:100%">⏳ 还没到这一顿，先照顾好现在的</div>
    </div>
    <div class="empty-tip" v-if="doses.length === 0">今天没有安排用药 · 好好休息</div>
  </div>
  <div class="e-tabbar-hint"><span>家人能实时看到你的记录</span><b>按时 · 长辈版</b></div>

  <!-- 盖章反馈层 -->
  <div class="overlay" v-if="feedback" style="align-items:center;justify-content:center">
    <div class="stamp-feedback">
      <div class="mark">✓</div>
      <div class="msg">{{ feedback }}</div>
      <div class="sub">已经告诉家人啦</div>
      <button class="btn" @click="feedback = ''">好 的</button>
    </div>
  </div>

  <!-- 跳过原因弹层 -->
  <div class="overlay" v-if="skipTarget" @click.self="skipTarget = null">
    <div class="sheet">
      <h3>为什么这顿先不吃？</h3>
      <button class="opt" v-for="(label, r) in reasons" :key="r" @click="skip(r)">{{ label }}</button>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { api, getToken, decodeJwt } from '../../api/client'
import { useAuthStore } from '../../stores/auth'

const auth = useAuthStore()
const doses = ref([])
const feedback = ref('')
const skipTarget = ref(null)
const nowCardId = ref(null)
const nowText = ref('')
const dateText = ref('')
const reasons = { NO_APPETITE: '没胃口', UNWELL: '身体不舒服', OTHER: '其他原因' }
const loadError = ref('')

const claims = decodeJwt(getToken())
const elderId = auth.elderId || claims.eid

const pendingCount = computed(() => doses.value.filter(d => d.status === 'PENDING').length)
const takenCount = computed(() => doses.value.filter(d => d.status === 'TAKEN').length)
const progressPct = computed(() => doses.value.length ? Math.round((takenCount.value / doses.value.length) * 100) : 0)

function fmtTime(s) { return s.slice(11, 16) }
function slotName(s) {
  const h = +s.slice(11, 13)
  if (h < 10) return '早餐时段'
  if (h < 15) return '午餐时段'
  if (h < 20) return '晚餐时段'
  return '睡前'
}
function policyText(d) {
  if (d.status === 'TAKEN') return '✓ 已服用，家人已知晓'
  if (d.status === 'MISSED') return '已超过补服窗口，漏了就跳过这顿'
  if (d.status === 'SKIPPED') return '这顿已跳过'
  return ({ SKIP: '漏了就跳过，不补服', TAKE_ASAP: '漏了 240 分钟内可补服', HALVE_NOTICE: '是否补服请咨询医生' })[d.missPolicy] || ''
}
function doseName(d) {
  // dose 卡只有展示文本：药名取 doseText 前缀（后端 M3 未存药名快照，前端展示剂量文本）
  return d.doseText || '本次用药'
}

// 「当前该吃哪颗」：取最近的 PENDING 卡
function refreshNowCard() {
  const now = new Date()
  const hhmm = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
  const pending = doses.value.filter(d => d.status === 'PENDING').sort((a, b) => a.plannedAt.localeCompare(b.plannedAt))
  const next = pending.find(d => fmtTime(d.plannedAt) <= hhmm) || pending[0]
  nowCardId.value = next ? next.id : (pending[0] ? pending[0].id : null)
}

let timer = null
onMounted(async () => {
  await load()
  timer = setInterval(() => {
    const d = new Date()
    nowText.value = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
    dateText.value = `${d.getMonth() + 1}月${d.getDate()}日 · 周${'日一二三四五六'[d.getDay()]}`
    refreshNowCard()
  }, 1000)
})
onUnmounted(() => clearInterval(timer))

async function load() {
  try {
    doses.value = await api(`/doses/today?elderId=${elderId}`)
    loadError.value = ''
    refreshNowCard()
  } catch (e) {
    loadError.value = (e.msg || '加载失败') + (e.code ? `（错误码 ${e.code}）` : '')
  }
}

async function take(d) {
  await api(`/doses/${d.id}/take`, { method: 'POST' })
  await load()
  feedback.value = `${fmtTime(d.plannedAt)} 的药已服用`
}

async function skip(reason) {
  await api(`/doses/${skipTarget.value.id}/skip`, { method: 'POST', body: { reason } })
  skipTarget.value = null
  await load()
}
</script>

<style scoped>
.e-statusbar {
  display: flex; justify-content: space-between; align-items: center;
  padding: 52px 28px 14px; background: linear-gradient(165deg, #FFF1E0 0%, var(--bg) 100%);
}
.e-statusbar .clock { font-size: 56px; font-weight: 800; font-variant-numeric: tabular-nums; color: var(--ink); }
.e-statusbar .date { font-size: 15px; font-weight: 700; color: var(--sub); background: #fff; border-radius: 999px; padding: 8px 16px; box-shadow: var(--shadow-card); }
.e-header { padding: 0 28px 20px; }
.e-header .who { font-size: 26px; font-weight: 800; }
.e-header .who small { font-size: 15px; font-weight: 700; color: var(--sub); margin-left: 10px; }
.e-progress { margin-top: 14px; height: 12px; border-radius: 999px; overflow: hidden; background: #fff; box-shadow: inset 0 1px 4px rgba(140, 95, 40, 0.12); }
.e-progress i { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, #F08A4B, var(--primary)); }
.e-progress-text { font-size: 14px; font-weight: 700; color: var(--sub); margin-top: 8px; }
.e-list { flex: 1; overflow-y: auto; padding: 18px 20px 120px; }
.e-card {
  background: #fff; border-radius: var(--r-card); box-shadow: var(--shadow-card);
  padding: 26px 22px 22px; margin-bottom: 18px; position: relative;
}
.e-card .timebadge {
  position: absolute; top: -14px; left: 22px; min-width: 76px; height: 40px; border-radius: 999px;
  background: var(--primary); color: #fff; font-size: 18px; font-weight: 800; padding: 0 14px;
  display: flex; align-items: center; justify-content: center; font-variant-numeric: tabular-nums;
  box-shadow: 0 5px 12px rgba(232, 118, 58, 0.32);
}
.e-card.upcoming { opacity: 0.6; }
.e-card.upcoming .timebadge { background: #EDE7DC; color: var(--sub); box-shadow: none; }
.e-card.done { background: var(--ok-soft); }
.e-card.done .timebadge { background: var(--ok); box-shadow: 0 5px 12px rgba(76, 158, 111, 0.3); }
.e-card.done .mark { position: absolute; top: 18px; right: 18px; width: 44px; height: 44px; border-radius: 50%; background: var(--ok); color: #fff; font-size: 22px; font-weight: 900; display: flex; align-items: center; justify-content: center; box-shadow: 0 4px 10px rgba(76, 158, 111, 0.35); }
.e-card.done .name, .e-card.done .dose { color: var(--ok); }
.e-card.missed { background: var(--miss-soft); }
.e-card.missed .timebadge { background: var(--miss); box-shadow: 0 5px 12px rgba(212, 90, 74, 0.3); }
.e-card.missed .missed-mark { position: absolute; top: 18px; right: 18px; width: 44px; height: 44px; border-radius: 50%; background: var(--miss); color: #fff; font-size: 20px; font-weight: 900; display: flex; align-items: center; justify-content: center; }
.e-card.missed .name, .e-card.missed .dose { color: var(--miss); }
.e-card .slot { font-size: 13px; font-weight: 700; color: var(--sub); margin: 4px 0 2px; }
.e-card .name { font-size: 30px; font-weight: 800; line-height: 1.2; }
.e-card .dose { font-size: 22px; font-weight: 800; color: var(--primary-deep); margin-top: 4px; }
.e-card.missed .dose { color: var(--miss); }
.e-card .policy {
  font-size: 14px; font-weight: 600; color: var(--sub); margin-top: 10px;
  background: var(--bg); border-radius: 10px; padding: 8px 12px; display: inline-block;
}
.e-card.missed .policy { background: #fff; }
.e-take {
  display: block; width: 100%; margin-top: 18px; height: 96px;
  background: linear-gradient(180deg, #F08A4B, var(--primary)); color: #fff;
  border: none; border-radius: var(--r-btn); cursor: pointer;
  font-size: 34px; font-weight: 900; letter-spacing: 8px; font-family: inherit;
  box-shadow: var(--shadow-btn); transition: transform 150ms, box-shadow 150ms;
}
.e-take:active { transform: translateY(4px); box-shadow: 0 3px 8px rgba(232, 118, 58, 0.28); }
.e-skip {
  display: block; width: 100%; margin-top: 12px; height: 62px;
  background: transparent; color: var(--sub); border: 2px dashed #DDD3C2;
  border-radius: var(--r-btn); font-size: 20px; font-weight: 700; cursor: pointer; font-family: inherit;
}
.e-tabbar-hint {
  position: absolute; bottom: 0; left: 0; right: 0; padding: 16px 28px 26px;
  background: rgba(250, 246, 240, 0.92); backdrop-filter: blur(8px);
  border-top: 1px solid var(--line); font-size: 14px; font-weight: 600;
  color: var(--sub); display: flex; justify-content: space-between; align-items: center;
}
.e-tabbar-hint b { color: var(--primary); font-weight: 800; }
.stamp-feedback {
  margin: auto; background: #fff; border-radius: 32px; width: 320px; padding: 44px 32px; text-align: center;
  box-shadow: 0 24px 60px rgba(0, 0, 0, 0.25);
}
.stamp-feedback .mark {
  width: 128px; height: 128px; margin: 0 auto 22px; border-radius: 50%;
  background: linear-gradient(180deg, #57B27E, var(--ok)); color: #fff;
  font-size: 62px; font-weight: 900; display: flex; align-items: center; justify-content: center;
  box-shadow: 0 12px 28px rgba(76, 158, 111, 0.4); animation: pop 420ms cubic-bezier(0.34, 1.56, 0.64, 1);
}
@keyframes pop { from { transform: scale(0.4); opacity: 0; } to { transform: scale(1); opacity: 1; } }
.stamp-feedback .msg { font-size: 26px; font-weight: 800; }
.stamp-feedback .sub { font-size: 16px; font-weight: 600; color: var(--sub); margin-top: 12px; line-height: 1.7; }
</style>
