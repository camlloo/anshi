const TOKEN_KEY = 'anshi.token'

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function setToken(t) {
  if (t) localStorage.setItem(TOKEN_KEY, t)
  else localStorage.removeItem(TOKEN_KEY)
}

/** 解析 JWT payload（拿 uid/eid/typ，前端仅用于路由与 elderId 取值）。 */
export function decodeJwt(token) {
  try {
    const payload = token.split('.')[1]
    return JSON.parse(decodeURIComponent(escape(atob(payload.replace(/-/g, '+').replace(/_/g, '/')))))
  } catch {
    return {}
  }
}

/** 统一 API 调用：注入 Bearer、解包 {code,msg,data}；业务错误抛 {code,msg,data}。 */
export async function api(path, { method = 'GET', body } = {}) {
  const headers = {}
  const token = getToken()
  if (token) headers.Authorization = 'Bearer ' + token
  let payload = body
  if (body !== undefined && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    payload = JSON.stringify(body)
  }
  const res = await fetch('/api' + path, { method, headers, body: payload })
  let json
  try {
    json = await res.json()
  } catch {
    throw { code: -1, msg: 'HTTP ' + res.status, data: null }
  }
  if (res.status === 401) {
    setToken('')
    location.reload()
    throw { code: 1002, msg: '登录已过期', data: null }
  }
  if (json.code !== 0) {
    throw { code: json.code, msg: json.msg, data: json.data }
  }
  return json.data
}
