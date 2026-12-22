import axios from 'axios'
import { clearSession } from '../auth'

const request = axios.create({
  baseURL: '/',
  timeout: 15000
})

request.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers = config.headers || {}
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (res) => {
    if (res.data instanceof Blob) return res.data
    if (res.data && res.data.code && res.data.code !== 200) {
      if (res.data.code === 401) clearSession()
      return Promise.reject(new Error(res.data.msg || '请求失败'))
    }
    return res.data
  },
  (err) => {
    if (err.response?.status === 401) clearSession()
    const msg = err.response?.data?.msg || err.message || '网络异常'
    return Promise.reject(new Error(msg))
  }
)

export default request
