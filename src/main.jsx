import React from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import App from './App'
import { seedDemo } from './seed'
import { startSync } from './sync'
seedDemo().then(() => {
  createRoot(document.getElementById('root')).render(<BrowserRouter><App /></BrowserRouter>)
  startSync()
})
if ('serviceWorker' in navigator && import.meta.env.PROD) navigator.serviceWorker.register('/sw.js')
