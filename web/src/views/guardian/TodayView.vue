<template>
  <div class="appbar">
    <span class="t">按时 · <span>家人版</span></span>
    <span class="live" :class="{ off: !stream.connected }"><i></i>{{ stream.connected ? '实时同步' : '连接中…' }}</span>
  </div>
  <div class="page-body">
    <div class="page-head">
      <h2>今日</h2>
      <button class="btn small" @click="$router.push('/app/wizard')">＋ 给长辈建档</button>
    </div>
    <div class="elder-chips">
      <button v-for="e in elders" :key="e.id" :class="{ on: e.id === elderId }" @click="elderId = e.id">{{ e.name }}</button>
    </div>
    <div class="live-banner" v-if="lastEvent">{{ liveText }}</div>
    <div class="empty-tip" v-if="doses.length === 0">今天还没有排药 · 去「药箱」为长辈建档</div>
    <div class="card" v-for="d in doses" :key="d.id" :style="d.status === 'MISSED' ? 'background:var(--miss-soft)' : ''">
      <div class="row1">
        <span style="font-size:16px;font-weight:800">{{ fmtTime(d.plannedAt) }} · {{ slotName(d.plannedAt) }}</span>
        <span class="badge" :class="badgeClass(d.status)">{{ badgeText(d.status) }}</span>
      </div>
      <div class="g-sub" style="margin-top:4px">{{ d.doseText }}</div>
      <div class="g-sub" v-if="d.status === 'PENDING'">{{ missPolicyHint(d) }}</div>
      <div class="g-sub" v-if="d.status === 'MISSED'">T+30min 已再催 · T+2h 已升级通知家人 · 状态由系统记录，不可人工改写</div>
      <div class="g-sub" v-if="d.status === 'SKIPPED' && d.skipReason">长辈主动跳过 · 原因：{{ reasonText(d.skipReason) }}</div>
    </div>
  </div>
  <TabBar active="today" />
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { api } from '../../api/client'
import { useStreamStore } from '../../stores/stream'
import TabBar from '../../components/TabBar.vue'

const stream = useStreamStore()
const elders = ref([])
const elderId = ref(null)
const doses = ref([])

const lastEvent = computed(() => stream.events[0] || null)
const liveText = computed(() => {
  if (!lastEvent.value) return ''
  const map = { dose_taken: '已确认服用', dose_missed: '已记为漏服', dose_skipped: '主动跳过了本次服药', dose_escalated: '服药超时，已升级通知家人' }
  const who = elders.value.find(e => e.id === lastEvent.value.data.elderId)
  return `${who ? who.name : '长辈'} ${map[lastEvent.value.type] || lastEvent.value.type}`
})

function fmtTime(s) { return s.slice(11, 16) }
function slotName(s) {
  const h = +s.slice(11, 13)
  if (h < 10) return '早餐时段'
  if (h < 15) return '午餐时段'
  if (h < 20) return '晚餐时段'
  return '睡前'
}
function badgeClass(s) { return ({ PENDING: 'pending', TAKEN: 'taken', MISSED: 'missed', SKIPPED: 'skipped', CANCELLED: 'dim' })[s] || 'dim' }
function badgeText(s) { return ({ PENDING: '待服用', TAKEN: '已服用', MISSED: '已漏服', SKIPPED: '已跳过', CANCELLED: '已取消' })[s] || s }
function missPolicyHint(d) {
  return ({ SKIP: '漏了就跳过，不补服', TAKE_ASAP: '240 分钟内可补服', HALVE_NOTICE: '是否补服请咨询医生' })[d.missPolicy] || ''
}
function reasonText(r) { return ({ NO_APPETITE: '没胃口', UNWELL: '身体不舒服', OTHER: '其他' })[r] || r }

async function load() {
  elders.value = await api('/elders')
  if (elderId.value == null && elders.value.length) elderId.value = elders.value[0].id
  if (elderId.value != null) doses.value = await api('/doses/today?elderId=' + elderId.value)
}

onMounted(async () => {
  stream.connect()
  await load()
})
watch(elderId, async () => { if (elderId.value != null) doses.value = await api('/doses/today?elderId=' + elderId.value) })
</script>

<style scoped>
.elder-chips { display: flex; gap: 8px; margin-bottom: 14px; overflow-x: auto; }
.elder-chips button {
  border: 1.5px solid var(--line); background: #fff; border-radius: 999px;
  padding: 9px 16px; font-size: 14px; font-weight: 700; color: var(--sub); cursor: pointer;
  font-family: inherit; transition: all 200ms; white-space: nowrap;
}
.elder-chips button.on { background: var(--primary); border-color: var(--primary); color: #fff; box-shadow: 0 5px 12px rgba(232,118,58,.25); }
.live-banner {
  background: var(--ok-soft); color: #2C6E4B; border-radius: 16px;
  padding: 12px 14px; font-size: 13px; font-weight: 600; margin-bottom: 14px; line-height: 1.6;
}
</style>
