import { defineStore } from 'pinia'
import { api, setToken, getToken, decodeJwt } from '../api/client'

export const useAuthStore = defineStore('auth', {
  state: () => {
    const token = getToken()
    const claims = token ? decodeJwt(token) : {}
    return {
      token,
      role: claims.typ === 'ELDER' ? 'ELDER' : claims.typ === 'USER' ? 'USER' : '',
      userId: claims.uid || null,
      elderId: claims.eid || null,
      username: '',
    }
  },
  actions: {
    async register(username, password) {
      await api('/auth/register', { method: 'POST', body: { username, password } })
      return this.login(username, password)
    },
    async login(username, password) {
      const data = await api('/auth/login', { method: 'POST', body: { username, password } })
      setToken(data.token)
      const claims = decodeJwt(data.token)
      this.token = data.token
      this.role = 'USER'
      this.userId = claims.uid
      this.username = data.username
    },
    /** 长辈配对：6 位码换短令牌（ elderId 从令牌 payload 解出）。 */
    async elderPair(code) {
      const data = await api('/auth/elder-code', { method: 'POST', body: { code } })
      setToken(data.token)
      const claims = decodeJwt(data.token)
      this.token = data.token
      this.role = 'ELDER'
      this.elderId = claims.eid
    },
    logout() {
      setToken('')
      this.$reset()
    },
  },
})
