<template>
  <div class="appbar"><span class="t">按时 · <span>家人版</span></span></div>
  <div class="page-body" style="padding-top:64px">
    <div style="text-align:center;padding:40px 0 48px">
      <div style="display:inline-block;font-size:30px;font-weight:900;color:#fff;letter-spacing:4px;background:linear-gradient(180deg,#F08A4B,var(--primary));border-radius:999px;padding:14px 40px;box-shadow:var(--shadow-btn)">按时</div>
      <div style="font-size:14px;font-weight:600;color:var(--sub);margin-top:18px">长辈的药，全家都放心</div>
    </div>
    <div class="card">
      <div class="error-tip" v-if="error">{{ error }}</div>
      <div class="g-field"><label>账号</label><div class="val"><input v-model.trim="username" placeholder="用户名"></div></div>
      <div class="g-field"><label>密码</label><div class="val"><input v-model="password" type="password" placeholder="密码" @keyup.enter="submit"></div></div>
      <button class="btn" :disabled="busy" @click="submit">{{ mode === 'login' ? '登 录' : '注 册 并 登 录' }}</button>
      <div style="text-align:center;margin-top:18px">
        <button class="ulink" @click="mode = mode === 'login' ? 'register' : 'login'">
          {{ mode === 'login' ? '没有账号？注册' : '已有账号？去登录' }}
        </button>
      </div>
      <div class="g-sub" style="text-align:center;margin-top:14px">长辈无需注册，在「家庭」页拿到配对码即可使用平板</div>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'

const router = useRouter()
const auth = useAuthStore()
const mode = ref('login')
const username = ref('')
const password = ref('')
const error = ref('')
const busy = ref(false)

async function submit() {
  error.value = ''
  if (!username.value || !password.value) { error.value = '请填写账号和密码'; return }
  busy.value = true
  try {
    if (mode.value === 'login') await auth.login(username.value, password.value)
    else await auth.register(username.value, password.value)
    router.push('/app/today')
  } catch (e) {
    error.value = e.msg || '操作失败'
  } finally {
    busy.value = false
  }
}
</script>
