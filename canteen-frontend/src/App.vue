<template>
  <div id="app-shell">
    <header v-if="!isLogin" class="topbar">
      <div class="brand">社区食堂营养配餐系统</div>
      <nav>
        <RouterLink v-for="item in visibleNav" :key="item.path" :to="item.path">{{ item.label }}</RouterLink>
      </nav>
      <div class="user">
        <span v-if="auth.user">{{ auth.user.realName || auth.user.username }}（{{ auth.user.roleName }}）</span>
        <button @click="logout">退出</button>
      </div>
    </header>
    <main class="page"><RouterView /></main>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { auth, clearSession, fetchMe, has } from './auth'

const route = useRoute()
const router = useRouter()
const isLogin = computed(() => route.meta.public === true)
const nav = [
  { path: '/base', label: '基础数据', permission: 'page:base' },
  { path: '/recipe', label: '周食谱', permission: 'page:recipe:view' },
  { path: '/order', label: '订餐厨房', permission: 'page:order' },
  { path: '/stats', label: '统计看板', permission: 'page:stats' },
  { path: '/reviews', label: '评价管理', permission: 'page:reviews' },
  { path: '/audit', label: '审计管理', permission: 'page:audit' },
  { path: '/users', label: '用户管理', permission: 'page:users' }
]
const visibleNav = computed(() => nav.filter(item => has(item.permission)))

function logout() {
  clearSession()
  router.push('/login')
}

void fetchMe().catch(() => {
  clearSession()
  router.replace('/login')
})
</script>

<style>
* { box-sizing: border-box; }
body { margin: 0; font-family: "Microsoft YaHei", Arial, sans-serif; background: #f5f7fa; color: #333; }
.topbar { display: flex; align-items: center; justify-content: space-between; padding: 0 24px; height: 56px; background: #1f4e79; color: #fff; }
.brand { font-size: 18px; font-weight: bold; }
.topbar nav { display: flex; gap: 16px; }
.topbar nav a { color: #dce6f2; text-decoration: none; }
.topbar nav a.router-link-active { color: #fff; font-weight: bold; }
.user { display: flex; gap: 10px; align-items: center; font-size: 13px; }
.page { padding: 20px; }
button { cursor: pointer; border: 1px solid #1f4e79; background: #1f4e79; color: #fff; border-radius: 4px; padding: 6px 12px; }
button.plain { background: #fff; color: #1f4e79; }
input, select { padding: 6px 8px; border: 1px solid #ccd4dd; border-radius: 4px; }
table { width: 100%; border-collapse: collapse; background: #fff; }
th, td { border: 1px solid #e3e8ee; padding: 8px; text-align: left; font-size: 13px; }
th { background: #f0f4f8; }
.card { background: #fff; border-radius: 6px; padding: 16px; box-shadow: 0 1px 4px rgba(0,0,0,.06); }
.row { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; margin-bottom: 12px; }
.error { color: #c0392b; font-size: 13px; }
</style>
