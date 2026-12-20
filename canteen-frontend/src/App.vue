<template>
  <div id="app-shell">
    <header v-if="!isLogin" class="topbar">
      <div class="brand">社区食堂营养配餐系统</div>
      <nav>
        <RouterLink to="/base">基础数据</RouterLink>
        <RouterLink to="/recipe">周食谱</RouterLink>
        <RouterLink to="/order">订餐厨房</RouterLink>
        <RouterLink to="/stats">统计看板</RouterLink>
        <RouterLink to="/audit">审计管理</RouterLink>
      </nav>
      <div class="user">
        <span>{{ username }}（{{ role }}）</span>
        <button @click="logout">退出</button>
      </div>
    </header>
    <main class="page"><RouterView /></main>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()
const isLogin = computed(() => route.path === '/login')
const routerRole = localStorage.getItem('role') || ''
function visible(key: string): boolean {
  const map: Record<string, string[]> = {
    base: ['ADMIN', 'NUTRITIONIST', 'RESIDENT', 'KITCHEN'],
    recipe: ['ADMIN', 'NUTRITIONIST', 'RESIDENT', 'KITCHEN'],
    order: ['ADMIN', 'KITCHEN', 'RESIDENT', 'NUTRITIONIST'],
    stats: ['ADMIN', 'KITCHEN'],
    audit: ['ADMIN']
  }
  return (map[key] || []).includes(routerRole)
}
const username = computed(() => localStorage.getItem('username') || '')
const role = computed(() => localStorage.getItem('roleName') || localStorage.getItem('role') || '')

function logout() {
  localStorage.clear()
  router.push('/login')
}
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
