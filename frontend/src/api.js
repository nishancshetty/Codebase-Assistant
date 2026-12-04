import axios from 'axios'

const baseURL = (import.meta.env.VITE_API_URL || '').replace(/\/+$/, '')

const api = axios.create({
  baseURL,
})

api.interceptors.response.use(
  res => res,
  err => {
    if (err?.response?.status === 405 && import.meta.env.PROD && !baseURL) {
      err.message =
        'Backend not connected: set VITE_API_URL in Vercel Environment Variables to your deployed backend-java URL and redeploy.'
    }
    return Promise.reject(err)
  }
)

export default api
