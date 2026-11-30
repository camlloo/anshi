<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span><span class="live">消息</span></div>
  <div class="page-body">
    <div class="page-head"><h2>消息</h2></div>
    <div class="empty-tip" v-if="list.length === 0">暂无消息</div>
    <div class="card msg" v-for="n in list" :key="n.id" style="display:flex;gap:12px">
      <div class="icon" :class="{ missed: isAlert(n.templateCode) }">{{ iconOf(n.templateCode) }}</div>
      <div class="body" style="flex:1;min-width:0">
        <div class="t1" style="font-size:15px;font-weight:800">{{ textOf(n.templateCode) }}</div>
        <div class="t2" style="font-size:13px;color:var(--sub);margin-top:3px">{{ contextOf(n) }}</div>
        <div class="st" style="font-size:12px;color:var(--sub);margin-top:6px;font-weight:600">
          {{ channelName(n.channel) }} · {{ statusOf(n) }} · {{ fmtTime(n.sentAt || n.createdAt) }}
        </div>
        <div class="g-actions" v-if="n.status === 'DEAD'">
          <button class="ulink" @click="resend(n)">人工重发</button>
        </div>
      </div>
    </div>
  </div>
  <TabBar active="messages" />
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { api } from '../../api/client'
import TabBar from '../../components/TabBar.vue'

const list = ref([])

const TEMPLATES = {
  DOSE_REMIND: ['到点啦，记得吃药', '✓'],
  DOSE_REMIND_AGAIN: ['还没确认服用哦，再提醒一次', '✓'],
  DOSE_ESCALATED: ['服药超时未确认，家人请关注', '✉'],
  DOSE_CONSULT_DOCTOR: ['是否补服请咨询医生，勿自行决定', '✉'],
  DOSE_MISSED: ['已记为漏服，请注意观察老人状态', '!'],
  DOSE_SKIPPED: ['长辈主动跳过了本次服药', '✓'],
  DRUG_RULE_CONFIRMED: ['配伍警示已确认', '✓'],
}
function textOf(code) { return (TEMPLATES[code] || [code, '✓'])[0] }
function iconOf(code) { return (TEMPLATES[code] || [])[1] || '✓' }
function isAlert(code) { return code === 'DOSE_MISSED' }
function channelName(c) { return c === 'SMS' ? '短信（模拟）' : '站内信' }
function statusOf(n) {
  return ({ PENDING: '待投递', SENT: '已送达', FAILED: `投递失败 · 已重试 ${n.retryCount} 次`, DEAD: '投递失败 · 已重试 5 次' })[n.status] || n.status
}
function contextOf(n) {
  const payload = typeof n.payload === 'string' ? JSON.parse(n.payload || '{}') : (n.payload || {})
  return payload.medication ? `与「${payload.medication}」相关` : `业务：${n.bizType} #${n.bizId}`
}
function fmtTime(s) { return s ? s.replace('T', ' ').slice(0, 16) : '' }

async function resend(n) {
  await api(`/notifications/${n.id}/resend`, { method: 'POST' })
  await load()
}

async function load() {
  const elders = await api('/elders')
  if (!elders.length) return
  list.value = await api(`/notifications?elderId=${elders[0].id}&page=1&size=50`).then(p => p.records || [])
}

onMounted(load)
</script>

<style scoped>
.msg .icon {
  width: 40px; height: 40px; border-radius: 14px; flex: none; background: var(--primary-soft);
  display: flex; align-items: center; justify-content: center; font-size: 17px; color: var(--primary);
}
.msg .icon.missed { background: var(--miss-soft); color: var(--miss); }
</style>
