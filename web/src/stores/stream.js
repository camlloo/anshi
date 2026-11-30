import { defineStore } from 'pinia'
import { getToken } from '../api/client'

/** 监督者控制台的 SSE 实时流（dose_taken / dose_missed / dose_skipped / dose_escalated）。 */
export const useStreamStore = defineStore('stream', {
  state: () => ({ connected: false, events: [] }),
  actions: {
    connect() {
      if (this.connected || !getToken()) return
      if (this._es) return
      const es = new EventSource('/api/stream?token=' + encodeURIComponent(getToken()))
      this._es = es
      es.onopen = () => { this.connected = true }
      es.onerror = () => { this.connected = false } // EventSource 自带重连
      for (const type of ['dose_taken', 'dose_missed', 'dose_skipped', 'dose_escalated']) {
        es.addEventListener(type, (e) => {
          let data = {}
          try { data = JSON.parse(e.data) } catch { /* 忽略坏帧 */ }
          this.events.unshift({ type, data, at: Date.now() })
          if (this.events.length > 50) this.events.pop()
        })
      }
    },
  },
})
