<template>
  <div class="pair-pad">
    <div class="brand">按时</div>
    <div class="lead">请输入家人告诉你的<br>6 位配对码</div>
    <div class="error-tip" v-if="error">{{ error }}</div>
    <div class="code-box"><span v-for="(c, i) in cells" :key="i">{{ c }}</span></div>
    <div class="keys">
      <button v-for="k in keys" :key="k" @click="press(k)">{{ k }}</button>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/auth'

const router = useRouter()
const auth = useAuthStore()
const keys = '1234567890'.split('')
const cells = ref(['', '', '', '', '', ''])
const error = ref('')
let idx = 0
let code = ''

async function press(k) {
  if (idx >= 6) return
  cells.value[idx] = k
  code += k
  idx++
  if (idx === 6) {
    error.value = ''
    try {
      await auth.elderPair(code)
      router.push('/elder/today')
    } catch (e) {
      error.value = e.msg || '配对失败，请重试'
      cells.value = ['', '', '', '', '', '']
      idx = 0
      code = ''
    }
  }
}
</script>

<style scoped>
.pair-pad { flex: 1; padding: 90px 30px 0; text-align: center; background: linear-gradient(180deg, #FFF1E0, var(--bg) 60%); }
.brand {
  display: inline-block; font-size: 34px; font-weight: 900; color: #fff; letter-spacing: 4px;
  background: linear-gradient(180deg, #F08A4B, var(--primary)); border-radius: 999px; padding: 14px 36px;
  box-shadow: var(--shadow-btn);
}
.lead { font-size: 18px; font-weight: 700; color: var(--sub); margin-top: 26px; line-height: 1.7; }
.code-box { display: flex; gap: 10px; justify-content: center; margin: 30px 0 6px; }
.code-box span {
  width: 52px; height: 68px; border-radius: 18px; background: #fff; box-shadow: var(--shadow-card);
  font-size: 38px; font-weight: 800; display: flex; align-items: center; justify-content: center;
  color: var(--ink); font-variant-numeric: tabular-nums;
}
.keys { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; padding: 10px 6px; max-width: 340px; margin: 0 auto; }
.keys button {
  height: 76px; border: none; border-radius: 20px; background: #fff; cursor: pointer;
  font-size: 32px; font-weight: 800; color: var(--ink); font-family: inherit;
  font-variant-numeric: tabular-nums; box-shadow: var(--shadow-card);
  transition: transform 120ms, background 120ms;
}
.keys button:active { transform: scale(0.94); background: var(--primary-soft); }
</style>
