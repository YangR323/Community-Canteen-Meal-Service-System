import { createRouter, createWebHistory } from 'vue-router'
import { auth, clearSession, fetchMe } from '../auth'

const routes = [
  { path: '/', redirect: '/login' },
  { path: '/login', component: () => import('../../views/Login.vue'), meta: { public: true } },
  { path: '/register', component: () => import('../../views/Register.vue'), meta: { public: true } },
  { path: '/base', component: () => import('../../views/BaseData.vue'), meta: { permission: 'page:base' } },
  { path: '/recipe', component: () => import('../../views/DietRecipe.vue'), meta: { permission: 'page:recipe:view' } },
  { path: '/order', component: () => import('../../views/OrderMeal.vue'), meta: { permission: 'page:order' } },
  { path: '/stats', component: () => import('../../views/DashboardStat.vue'), meta: { permission: 'page:stats' } },
  { path: '/reviews', component: () => import('../../views/ReviewManage.vue'), meta: { permission: 'page:reviews' } },
  { path: '/audit', component: () => import('../../views/AuditManage.vue'), meta: { permission: 'page:audit' } },
  { path: '/users', component: () => import('../../views/UserManage.vue'), meta: { permission: 'page:users' } }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to) => {
  if (to.meta.public) {
    if (to.path === '/login' && localStorage.getItem('token')) {
      try {
        const user = await fetchMe()
        return user.home
      } catch {
        clearSession()
      }
    }
    return true
  }
  if (!localStorage.getItem('token')) {
    return '/login'
  }
  try {
    const user = auth.ready && auth.user ? auth.user : await fetchMe()
    const need = to.meta.permission as string | undefined
    if (need && !user.permissions.includes(need)) {
      return user.home === '/' + to.path.split('/')[1] ? '/login' : user.home
    }
  } catch {
    clearSession()
    return '/login'
  }
  return true
})

export default router
