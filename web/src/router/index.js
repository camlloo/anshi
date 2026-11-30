import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', redirect: '/login' },
    { path: '/login', component: () => import('../views/guardian/LoginView.vue') },
    { path: '/app/today', meta: { role: 'USER' }, component: () => import('../views/guardian/TodayView.vue') },
    { path: '/app/report', meta: { role: 'USER' }, component: () => import('../views/guardian/ReportView.vue') },
    { path: '/app/cabinet', meta: { role: 'USER' }, component: () => import('../views/guardian/CabinetView.vue') },
    { path: '/app/messages', meta: { role: 'USER' }, component: () => import('../views/guardian/MessagesView.vue') },
    { path: '/app/family', meta: { role: 'USER' }, component: () => import('../views/guardian/FamilyView.vue') },
    { path: '/app/wizard', meta: { role: 'USER' }, component: () => import('../views/guardian/WizardView.vue') },
    { path: '/elder/pair', component: () => import('../views/elder/PairView.vue') },
    { path: '/elder/today', meta: { role: 'ELDER' }, component: () => import('../views/elder/TodayView.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.role && auth.role !== to.meta.role) {
    return auth.role === 'ELDER' ? '/elder/today' : '/'
  }
  if (to.path === '/login' && auth.role) {
    return auth.role === 'ELDER' ? '/elder/today' : '/app/today'
  }
})

export default router
