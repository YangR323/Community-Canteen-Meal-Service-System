import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/', redirect: '/login' },
  { path: '/login', component: () => import('../../views/Login.vue'), meta: { public: true } },
  { path: '/base', component: () => import('../../views/BaseData.vue'), meta: { roles: ['ADMIN', 'NUTRITIONIST', 'RESIDENT', 'KITCHEN'] } },
  { path: '/recipe', component: () => import('../../views/DietRecipe.vue'), meta: { roles: ['ADMIN', 'NUTRITIONIST', 'RESIDENT', 'KITCHEN'] } },
  { path: '/order', component: () => import('../../views/OrderMeal.vue'), meta: { roles: ['ADMIN', 'KITCHEN', 'RESIDENT', 'NUTRITIONIST'] } },
  { path: '/stats', component: () => import('../../views/DashboardStat.vue'), meta: { roles: ['ADMIN', 'KITCHEN'] } },
  { path: '/audit', component: () => import('../../views/AuditManage.vue'), meta: { roles: ['ADMIN'] } }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  if (to.meta.public) {
    return true
  }
  const token = localStorage.getItem('token')
  if (!token) {
    return '/login'
  }
  const role = localStorage.getItem('role') || ''
  const roles = to.meta.roles as string[] | undefined
  if (roles && !roles.includes(role)) {
    return '/recipe'
  }
  return true
})

export default router
