<template>
  <nav class="g-tabbar">
    <button :class="{ on: active === 'today' }" @click="$router.push('/app/today')"><b>☀</b>今日</button>
    <button :class="{ on: active === 'report' }" @click="$router.push('/app/report')"><b>▦</b>周报</button>
    <button :class="{ on: active === 'cabinet' }" @click="$router.push('/app/cabinet')"><b>▣</b>药箱</button>
    <button :class="{ on: active === 'messages' }" @click="$router.push('/app/messages')"><b>✉</b>消息</button>
    <button :class="{ on: active === 'family' }" @click="$router.push('/app/family')"><b>家</b>家庭</button>
  </nav>
</template>

<script setup>
defineProps({ active: { type: String, required: true } })
</script>
