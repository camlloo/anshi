<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span><span class="live">家庭</span></div>
  <div class="page-body">
    <div class="page-head"><h2>家庭</h2></div>

    <!-- 无档案：先创建长辈 -->
    <div class="card" v-if="!elder">
      <div class="row1"><span style="font-size:17px;font-weight:800">创建长辈档案</span></div>
      <div class="g-sub" style="margin-top:4px">先给长辈建一个档案，之后在「今日」页给他建档用药</div>
      <div class="error-tip" v-if="createError">{{ createError }}</div>
      <div class="g-field"><label>长辈姓名</label><div class="val"><input v-model="createForm.name" placeholder="如 王秀兰"></div></div>
      <div class="g-field"><label>生日（可空）</label><div class="val"><input v-model="createForm.birthday" placeholder="1948-03-01"></div></div>
      <button class="btn" :disabled="!createForm.name.trim()" @click="createElder">创建档案</button>
    </div>

    <div class="card" v-if="elder">
      <div class="row1"><span style="font-size:17px;font-weight:800">{{ elder.name }}</span><span class="badge taken">档案</span></div>
      <div class="g-sub" style="margin-top:4px">饭点时钟：早餐 {{ meal.breakfast }} · 午餐 {{ meal.lunch }} · 晚餐 {{ meal.dinner }}<br>改饭点只影响之后新展开的服药计划，已生成的记录不变</div>
      <div class="g-actions"><button class="btn ghost small" @click="openMeal">修改饭点时钟</button></div>
    </div>

    <div class="card" v-if="elder">
      <div class="row1"><span style="font-size:17px;font-weight:800">长辈平板配对码</span><span class="badge pending">{{ Math.max(0, Math.round(code.expiresInSeconds / 60)) }} 分钟后刷新</span></div>
      <div class="g-sub" style="margin-top:4px">长辈在平板上输入这 6 位码即可登录自己的服药卡，无需注册账号</div>
      <div class="pair-code"><b v-for="(c, i) in code.code.split('')" :key="i">{{ c }}</b></div>
      <div class="g-actions"><button class="btn ghost-gray small" @click="rotate">刷新配对码（旧码立即作废）</button></div>
    </div>

    <div class="g-sub" style="margin:6px 2px 10px;font-weight:800">家庭成员（{{ members.length }}）</div>
    <div class="card member" v-for="m in members" :key="m.userId" style="display:flex;align-items:center;gap:12px">
      <div class="avatar">{{ roleText(m.role) === '创建者' ? '我' : '家' }}</div>
      <div class="info" style="flex:1">
        <b style="font-size:15px;font-weight:800">{{ m.username || '成员 #' + m.userId }}</b>
        <span style="display:block;font-size:12px;color:var(--sub);margin-top:2px">{{ m.phone || '未绑定手机号' }}</span>
      </div>
      <span class="badge" :class="m.role === 'OWNER' ? 'taken' : 'pending'">{{ roleText(m.role) }}</span>
      <button class="ulink" v-if="isOwner && m.role !== 'OWNER'" style="color:var(--miss)" @click="removeTarget = m">移除</button>
    </div>
    <button class="btn ghost" style="margin-top:2px" @click="showInvite = true">＋ 邀请家人（输入手机号）</button>

    <div class="disclaimer" style="background:var(--skip-soft);border-radius:16px;padding:14px 16px;margin-top:16px">
      <p style="font-size:12px;line-height:1.7;color:var(--sub);font-weight:600">「按时」是服药提醒与家庭协同工具，不构成医疗建议。补服策略来自预设规则，用药请遵医嘱。</p>
    </div>
  </div>
  <TabBar active="family" />

  <!-- 邀请弹层 -->
  <div class="overlay" v-if="showInvite" @click.self="showInvite = false">
    <div class="sheet">
      <h3>邀请家人</h3>
      <div class="desc">对方需已注册「按时」账号；邀请后即可查看服药动态并接收漏服通知。</div>
      <div class="error-tip" v-if="inviteError">{{ inviteError }}</div>
      <div class="g-field"><label>手机号</label><div class="val"><input v-model="invitePhone" placeholder="对方注册手机号"></div></div>
      <button class="btn" :disabled="!invitePhone.trim()" @click="invite">发送邀请</button>
      <button class="btn ghost-gray" @click="showInvite = false">取消</button>
    </div>
  </div>

  <!-- 移除弹层 -->
  <div class="overlay" v-if="removeTarget" @click.self="removeTarget = null">
    <div class="sheet">
      <h3>移除家庭成员</h3>
      <div class="desc">移除后将不再收到漏服通知，也无法查看服药记录。</div>
      <button class="btn danger" @click="doRemove">确认移除</button>
      <button class="btn ghost-gray" @click="removeTarget = null">取消</button>
    </div>
  </div>

  <!-- 修改饭点弹层 -->
  <div class="overlay" v-if="showMeal" @click.self="showMeal = false">
    <div class="sheet">
      <h3>修改饭点时钟</h3>
      <div class="desc">药卡的「早餐后 30 分钟」等时间都跟着饭点走。改饭点只影响之后新展开的计划。</div>
      <div class="g-field"><label>早餐</label><div class="val"><input v-model="mealForm.breakfast"></div></div>
      <div class="g-field"><label>午餐</label><div class="val"><input v-model="mealForm.lunch"></div></div>
      <div class="g-field"><label>晚餐</label><div class="val"><input v-model="mealForm.dinner"></div></div>
      <button class="btn" @click="saveMeal">保存</button>
      <button class="btn ghost-gray" @click="showMeal = false">取消</button>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { api } from '../../api/client'
import { useAuthStore } from '../../stores/auth'
import TabBar from '../../components/TabBar.vue'

const auth = useAuthStore()
const elder = ref(null)
const code = ref({ code: '------', expiresInSeconds: 0 })
const members = ref([])
const isOwner = computed(() => elder.value?.role === 'OWNER')
const meal = computed(() => elder.value?.mealClock || {})
const mealForm = reactive({ breakfast: '07:30', lunch: '12:00', dinner: '18:30' })
const showInvite = ref(false)
const invitePhone = ref('')
const inviteError = ref('')
const removeTarget = ref(null)
const showMeal = ref(false)
const createError = ref('')
const createForm = reactive({ name: '', birthday: '' })

function roleText(role) { return role === 'OWNER' ? '创建者' : '家人' }

async function createElder() {
  createError.value = ''
  try {
    await api('/elders', {
      method: 'POST',
      body: { name: createForm.name.trim(), birthday: createForm.birthday || undefined, mealClock: { breakfast: '07:30', lunch: '12:00', dinner: '18:30' } },
    })
    createForm.name = ''; createForm.birthday = ''
    await load()
  } catch (e) {
    createError.value = e.msg || '创建失败'
  }
}

async function load() {
  const elders = await api('/elders')
  elder.value = elders[0] || null
  if (!elder.value) return
  Object.assign(mealForm, { breakfast: meal.value.breakfast || '07:30', lunch: meal.value.lunch || '12:00', dinner: meal.value.dinner || '18:30' })
  code.value = await api(`/elders/${elder.value.id}/pair-code`)
  members.value = await api(`/elders/${elder.value.id}/members`)
}

async function rotate() {
  code.value = await api(`/elders/${elder.value.id}/pair-code`, { method: 'POST' })
}

async function invite() {
  inviteError.value = ''
  try {
    await api(`/elders/${elder.value.id}/members`, { method: 'POST', body: { phone: invitePhone.value.trim() } })
    showInvite.value = false
    invitePhone.value = ''
    members.value = await api(`/elders/${elder.value.id}/members`)
  } catch (e) {
    inviteError.value = e.msg || '邀请失败'
  }
}

async function doRemove() {
  await api(`/elders/${elder.value.id}/members/${removeTarget.value.userId}`, { method: 'DELETE' })
  removeTarget.value = null
  members.value = await api(`/elders/${elder.value.id}/members`)
}

async function saveMeal() {
  await api(`/elders/${elder.value.id}`, { method: 'PUT', body: { mealClock: mealForm } })
  showMeal.value = false
  await load()
}

onMounted(load)
</script>

<style scoped>
.pair-code { display: flex; gap: 8px; margin-top: 12px; }
.pair-code b {
  width: 42px; height: 54px; border-radius: 14px; background: var(--primary-soft);
  display: flex; align-items: center; justify-content: center;
  font-size: 24px; font-weight: 800; color: var(--primary-deep); font-variant-numeric: tabular-nums;
}
</style>
