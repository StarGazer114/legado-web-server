import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import { router } from './router'
import { registerAssetServiceWorker } from './utils/assetCache'
import './styles/tokens.css'
import './styles/themes.css'

registerAssetServiceWorker()

const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
