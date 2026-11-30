<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span><span class="live">周报</span></div>
  <div class="page-body">
    <div class="page-head"><h2>周报</h2></div>
    <div class="week-pager">
      <button @click="offset--">‹</button>
      <span>{{ weekLabel }}</span>
      <button @click="offset++">›</button>
    </div>
    <div class="empty-tip" v-if="!report">加载中…</div>
    <template v-else>
      <div class="card" style="display:flex;gap:18px;align-items:center">
        <div class="ring" :style="{ background: ringBg }"><i><b>{{ pctText }}</b><span>本周依从率</span></i></div>
        <div style="flex:1">
          <div style="font-size:16px;font-weight:800;margin-bottom:8px">{{ elderName }}</div>
          <div class="trend-chip" :class="{ down: isDown }" v-if="report.trendVsLastWeek.delta !== null">
            <span>{{ report.trendVsLastWeek.delta >= 0 ? '↑' : '↓' }}</span>
            比上周 {{ fmtDelta(report.trendVsLastWeek.delta) }}
            <span class="vs">上周 {{ Math.round(report.trendVsLastWeek.lastWeek * 100) }}%</span>
          </div>
          <div class="g-sub" style="margin-top:10px">{{ rangeText }}<br>待服与已取消不计入依从率</div>
        </div>
      </div>
      <div class="card heatmap">
        <div class="hm-title">漏服分布 · 每周 × 每时段（数字为漏服次数）</div>
        <table>
          <tr><th></th><th>早</th><th>午</th><th>晚</th><th>睡前</th></tr>
          <tr v-for="(row, day) in report.missedBySlot" :key="day">
            <td class="rowlab">{{ weekDays[day] }}</td>
            <td v-for="(v, slot) in row" :key="slot"><span class="cell" :class="cellClass(v)">{{ v || '·' }}</span></td>
          </tr>
        </table>
      </div>
      <div class="card insight" v-for="(text, i) in report.insights" :key="i">
        <span class="dot"></span><p>{{ text }}</p>
      </div>
    </template>
  </div>
  <TabBar active="report" />
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../../api/client'
import { useAuthStore } from '../../stores/auth'
import TabBar from '../../components/TabBar.vue'

const auth = useAuthStore()
const offset = ref(0)
const report = ref(null)
const elderName = ref('')

const weekDays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

// week 参数 = 本周内任意日期（ISO 周一起算）
function weekRefDate() {
  const d = new Date()
  const day = (d.getDay() + 6) % 7 // 周一=0
  d.setDate(d.getDate() - day + offset.value * 7)
  return d.toISOString().slice(0, 10)
}
const weekLabel = computed(() => {
  const d = new Date()
  const day = (d.getDay() + 6) % 7
  d.setDate(d.getDate() - day + offset.value * 7)
  const end = new Date(d); end.setDate(end.getDate() + 6)
  const f = (x) => `${x.getMonth() + 1}月${x.getDate()}日`
  return `${f(d)} – ${f(end)}`
})
const rangeText = computed(() => weekLabel.value + ' · ' + (report.value?.weekStart || ''))

const pctText = computed(() => report.value?.adherence == null ? '--' : Math.round(report.value.adherence * 100) + '%')
const ringBg = computed(() => {
  const a = report.value?.adherence
  if (a == null) return '#F0E7D8'
  return `conic-gradient(var(--primary) 0deg ${Math.round(a * 360)}deg, #F0E7D8 ${Math.round(a * 360)}deg 360deg)`
})
const isDown = computed(() => (report.value?.trendVsLastWeek?.delta ?? 0) < 0)
function fmtDelta(d) { return (d >= 0 ? '+' : '') + Math.round(d * 100) + '%' }
function cellClass(v) { return v >= 3 ? 'm3' : v === 2 ? 'm2' : v === 1 ? 'm1' : '' }

async function load() {
  const elders = await api('/elders')
  const elder = elders[0]
  if (!elder) return
  elderName.value = elder.name
  report.value = await api(`/reports/weekly?elderId=${elder.id}&week=${weekRefDate()}`)
}

onMounted(load)
watch(offset, load)
import { watch } from 'vue'
</script>

<style scoped>
.ring { width: 132px; height: 132px; border-radius: 50%; flex: none; display: flex; align-items: center; justify-content: center; }
.ring i {
  width: 100px; height: 100px; border-radius: 50%; background: #fff; font-style: normal;
  display: flex; flex-direction: column; align-items: center; justify-content: center;
  box-shadow: 0 4px 12px rgba(140, 95, 40, 0.08);
}
.ring i b { font-size: 26px; font-weight: 800; color: var(--primary-deep); font-variant-numeric: tabular-nums; }
.ring i span { font-size: 11px; color: var(--sub); font-weight: 700; }
.trend-chip {
  display: inline-flex; align-items: center; gap: 6px; background: var(--ok-soft); color: var(--ok);
  border-radius: 999px; padding: 6px 14px; font-size: 13px; font-weight: 800;
}
.trend-chip.down { background: var(--miss-soft); color: var(--miss); }
.trend-chip .vs { font-weight: 600; color: var(--sub); }
.week-pager { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; font-size: 15px; font-weight: 800; }
.week-pager button { border: none; background: #fff; border-radius: 12px; padding: 7px 14px; cursor: pointer; font-size: 15px; box-shadow: var(--shadow-card); color: var(--ink); font-family: inherit; font-weight: 800; }
.heatmap .hm-title { font-size: 13px; font-weight: 800; color: var(--sub); margin-bottom: 12px; }
.heatmap table { width: 100%; border-collapse: collapse; }
.heatmap th { font-size: 12px; font-weight: 700; color: var(--sub); padding: 4px 0; }
.heatmap td { text-align: center; padding: 3px; }
.heatmap td .cell {
  width: 36px; height: 36px; margin: 0 auto; border-radius: 12px; background: var(--bg);
  display: flex; align-items: center; justify-content: center; font-size: 14px; font-weight: 800;
  color: #CFC7B8; font-variant-numeric: tabular-nums;
}
.heatmap td .cell.m1 { background: var(--warn-soft); color: var(--warn); }
.heatmap td .cell.m2 { background: #F5C08A; color: #8A5210; }
.heatmap td .cell.m3 { background: var(--miss); color: #fff; }
.heatmap .rowlab { font-size: 12px; font-weight: 700; color: var(--sub); }
</style>
