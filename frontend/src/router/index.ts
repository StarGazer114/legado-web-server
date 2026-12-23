import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '@/views/HomeView.vue'
import BookshelfView from '@/views/BookshelfView.vue'
import ExploreView from '@/views/ExploreView.vue'
import ReaderView from '@/views/ReaderView.vue'
import SettingsView from '@/views/SettingsView.vue'
import SyncAndUploadView from '@/views/SyncAndUploadView.vue'
import SourceWorkbenchView from '@/views/SourceWorkbenchView.vue'
import ReplaceRuleView from '@/views/ReplaceRuleView.vue'

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'home', component: HomeView },
    { path: '/bookshelf', name: 'shelf', component: BookshelfView },
    { path: '/explore', name: 'explore', component: ExploreView },
    { path: '/read', name: 'reader', component: ReaderView, meta: { fullscreen: true } },
    { path: '/settings', name: 'settings', component: SettingsView },
    { path: '/settings/sync', name: 'sync', component: SyncAndUploadView },
    { path: '/settings/sources', name: 'sources', component: SourceWorkbenchView },
    { path: '/settings/rss', name: 'rssSources', component: SourceWorkbenchView },
    { path: '/settings/replace', name: 'replace', component: ReplaceRuleView },
    // Legacy route compatibility redirects
    { path: '/sync', redirect: '/settings/sync' },
    { path: '/sources', redirect: '/settings/sources' },
    { path: '/bookSource', redirect: '/settings/sources' },
    { path: '/rssSource', redirect: '/settings/rss' },
    { path: '/replace', redirect: '/settings/replace' },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})
