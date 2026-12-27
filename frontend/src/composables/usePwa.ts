import { computed, ref, watch } from 'vue'
import { useUserStore } from '@/stores/user'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import {
  NOTE_DRAFT_KEY_PREFIX,
  currentDraftPrefix,
  parseNoteDraft,
  saveNoteDraft,
  type NoteDraft
} from '@/utils/notePersistence'

export { NOTE_DRAFT_KEY_PREFIX }
export const NOTE_DRAFT_CHANGED_EVENT = 'xingyue:note-drafts-changed'
const INSTALL_DISMISS_STORAGE_KEY = 'xingyue-pwa-install-dismissed-at'
const LEGACY_INSTALL_DISMISS_STORAGE_KEY = 'zhixu-pwa-install-dismissed-at'
const DISMISS_TTL_MS = 7 * 24 * 60 * 60 * 1000

export interface BeforeInstallPromptEvent extends Event {
  readonly platforms?: string[]
  prompt: () => Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>
}

export interface StoredLocalNoteDraft extends NoteDraft {
  storageKey: string
  raw: string
}

export const notifyLocalNoteDraftsChanged = () => {
  if (typeof window === 'undefined') return
  window.dispatchEvent(new CustomEvent(NOTE_DRAFT_CHANGED_EVENT))
}

export const listLocalNoteDrafts = (
  storage: Pick<Storage, 'length' | 'key' | 'getItem'> | null = null
): StoredLocalNoteDraft[] => {
  const prefix = currentDraftPrefix()
  if (!prefix) return []
  const drafts: StoredLocalNoteDraft[] = []
  try {
    const target = storage ?? window.localStorage
    for (let i = 0; i < target.length; i++) {
      const key = target.key(i)
      if (!key || !key.startsWith(prefix)) continue
      const raw = target.getItem(key)
      if (!raw) continue
      try {
        drafts.push({ ...parseNoteDraft(raw), storageKey: key, raw })
      } catch {
        // Ignore malformed local drafts.
      }
    }
  } catch {
    return []
  }
  return drafts
}

export const countLocalNoteDrafts = (storage?: Pick<Storage, 'length' | 'key' | 'getItem'> | null) =>
  listLocalNoteDrafts(storage).length

export const isStandaloneDisplayMode = () => {
  if (typeof window === 'undefined') return false
  const mediaStandalone =
    typeof window.matchMedia === 'function' && window.matchMedia('(display-mode: standalone)').matches
  const iosStandalone = Boolean((window.navigator as Navigator & { standalone?: boolean }).standalone)
  return mediaStandalone || iosStandalone
}

export const isIosSafariBrowser = () => {
  if (typeof navigator === 'undefined') return false
  const ua = navigator.userAgent || ''
  const isIos = /iPad|iPhone|iPod/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  const isWebKit = /WebKit/i.test(ua) && !/CriOS|FxiOS|OPiOS|EdgiOS/i.test(ua)
  return isIos && isWebKit
}

const isInstallPromptDismissed = () => {
  try {
    let raw = localStorage.getItem(INSTALL_DISMISS_STORAGE_KEY)
    if (!raw) {
      raw = localStorage.getItem(LEGACY_INSTALL_DISMISS_STORAGE_KEY)
      if (raw) {
        localStorage.setItem(INSTALL_DISMISS_STORAGE_KEY, raw)
        localStorage.removeItem(LEGACY_INSTALL_DISMISS_STORAGE_KEY)
      }
    }
    if (!raw) return false
    const timestamp = Number(raw)
    return Number.isFinite(timestamp) && Date.now() - timestamp < DISMISS_TTL_MS
  } catch {
    return false
  }
}

const deferredPrompt = ref<BeforeInstallPromptEvent | null>(null)
const isOnline = ref(typeof navigator === 'undefined' ? true : navigator.onLine !== false)
const isStandalone = ref(isStandaloneDisplayMode())
const isIosSafari = ref(isIosSafariBrowser())
const installDismissed = ref(isInstallPromptDismissed())
const updateReady = ref(false)
const updateDismissed = ref(false)
const pendingDraftCount = ref(0)
const syncingDrafts = ref(false)
const lastSyncMessage = ref('')
let swRegistration: ServiceWorkerRegistration | null = null
let initialized = false
let sessionGeneration = 0

export const refreshPendingDraftCount = () => {
  pendingDraftCount.value = countLocalNoteDrafts()
  return pendingDraftCount.value
}

export const syncPendingNoteDrafts = async (): Promise<{ synced: number; failed: number }> => {
  if (!isOnline.value || syncingDrafts.value) {
    return { synced: 0, failed: 0 }
  }
  const user = useUserStore()
  const token = user.token
  const prefix = currentDraftPrefix()
  const generation = sessionGeneration
  const sameSession = () => generation === sessionGeneration && user.token === token && currentDraftPrefix() === prefix
  const { activeDraft } = useNoteWorkspace()
  const drafts = listLocalNoteDrafts()
  if (!drafts.length) {
    pendingDraftCount.value = 0
    return { synced: 0, failed: 0 }
  }
  syncingDrafts.value = true
  lastSyncMessage.value = ''
  let synced = 0
  let failed = 0
  try {
    for (const draft of drafts) {
      if (!sameSession()) break
      try {
        const unchanged = () => localStorage.getItem(draft.storageKey) === draft.raw
        if (!unchanged()) continue
        if (activeDraft.value?.storageKey === draft.storageKey) {
          const saved = await activeDraft.value.save()
          if (saved && sameSession() && localStorage.getItem(draft.storageKey) === null) synced++
          else failed++
          continue
        }
        const isCurrent = () => sameSession() && activeDraft.value?.storageKey !== draft.storageKey && unchanged()
        await saveNoteDraft(draft, isCurrent)
        if (!isCurrent()) continue
        localStorage.removeItem(draft.storageKey)
        synced++
      } catch {
        failed++
      }
    }
  } finally {
    if (generation === sessionGeneration) syncingDrafts.value = false
    refreshPendingDraftCount()
    if (sameSession() && synced > 0) {
      lastSyncMessage.value =
        failed > 0
          ? `已同步 ${synced} 份笔记草稿，另有 ${failed} 份需在笔记内确认。`
          : `已同步 ${synced} 份本地笔记草稿。`
      notifyLocalNoteDraftsChanged()
    }
  }
  return sameSession() ? { synced, failed } : { synced: 0, failed: 0 }
}

export const initPwa = () => {
  if (initialized || typeof window === 'undefined') return
  initialized = true

  isOnline.value = navigator.onLine !== false
  isStandalone.value = isStandaloneDisplayMode()
  isIosSafari.value = isIosSafariBrowser()
  const user = useUserStore()
  const workspace = useNoteWorkspace()
  watch(
    [() => user.token, () => user.profile?.id],
    () => {
      sessionGeneration++
      // 编辑器可能仍在懒加载或已随页面卸载，不能把上一账号的打开请求带入新会话。
      workspace.visible.value = false
      workspace.request.value = null
      workspace.activeDraft.value = null
      syncingDrafts.value = false
      lastSyncMessage.value = ''
      refreshPendingDraftCount()
    },
    { flush: 'sync' }
  )
  refreshPendingDraftCount()

  window.addEventListener('online', () => {
    isOnline.value = true
    refreshPendingDraftCount()
  })
  window.addEventListener('offline', () => {
    isOnline.value = false
    refreshPendingDraftCount()
  })
  window.addEventListener(NOTE_DRAFT_CHANGED_EVENT, () => {
    refreshPendingDraftCount()
  })
  window.addEventListener('storage', (event) => {
    if (!event.key || event.key.startsWith(NOTE_DRAFT_KEY_PREFIX)) {
      refreshPendingDraftCount()
    }
  })

  window.addEventListener('beforeinstallprompt', (event) => {
    event.preventDefault()
    deferredPrompt.value = event as BeforeInstallPromptEvent
  })
  window.addEventListener('appinstalled', () => {
    deferredPrompt.value = null
    isStandalone.value = true
    installDismissed.value = true
  })

  if ('serviceWorker' in navigator && import.meta.env.PROD) {
    window.addEventListener('load', () => {
      const hadControllerOnLoad = Boolean(navigator.serviceWorker.controller)
      const loadStartedAt = Date.now()
      void navigator.serviceWorker
        .register('/sw.js', { scope: '/' })
        .then((registration) => {
          swRegistration = registration
          if (registration.waiting) {
            // 页面刚打开时通过 network-first 已加载最新 index.html，静默激活残留 waiting SW 避免误弹横幅。
            registration.waiting.postMessage({ type: 'SKIP_WAITING' })
          }
          registration.addEventListener('updatefound', () => {
            const installing = registration.installing
            if (!installing) return
            installing.addEventListener('statechange', () => {
              if (
                installing.state === 'installed' &&
                hadControllerOnLoad &&
                navigator.serviceWorker.controller &&
                registration.waiting
              ) {
                // 刚加载首屏 10 秒内触发的 SW 升级（用户已拿到最新 HTML）静默接管，不打扰新进入的用户；
                // 仅在会话使用中发现后续新版本部署时温和提示刷新。
                if (Date.now() - loadStartedAt < 10000) {
                  registration.waiting.postMessage({ type: 'SKIP_WAITING' })
                } else {
                  updateDismissed.value = false
                  updateReady.value = true
                }
              }
            })
          })
        })
        .catch(() => {
          // Non-HTTPS IP origins or restricted WebViews may decline SW registration; ignore silently.
        })
    })
  }
}

export const usePwa = () => {
  const hasNativeInstallPrompt = computed(() => Boolean(deferredPrompt.value) && !isStandalone.value)
  const canInstallNative = computed(
    () => Boolean(deferredPrompt.value) && !isStandalone.value && !installDismissed.value
  )
  const showIosInstallHint = computed(
    () => isIosSafari.value && !isStandalone.value && !installDismissed.value && !deferredPrompt.value
  )

  const promptInstall = async () => {
    if (!deferredPrompt.value) return false
    const promptEvent = deferredPrompt.value
    deferredPrompt.value = null
    await promptEvent.prompt()
    const choice = await promptEvent.userChoice
    if (choice.outcome === 'accepted') {
      isStandalone.value = true
      return true
    }
    dismissInstallPrompt()
    return false
  }

  const dismissInstallPrompt = () => {
    installDismissed.value = true
    try {
      localStorage.setItem(INSTALL_DISMISS_STORAGE_KEY, String(Date.now()))
    } catch {
      // ignore
    }
  }

  const applyAppUpdate = () => {
    updateReady.value = false
    if (swRegistration?.waiting) {
      let reloaded = false
      const reloadOnce = () => {
        if (reloaded) return
        reloaded = true
        window.location.reload()
      }
      navigator.serviceWorker?.addEventListener('controllerchange', reloadOnce, { once: true })
      swRegistration.waiting.postMessage({ type: 'SKIP_WAITING' })
      window.setTimeout(reloadOnce, 800)
      return
    }
    window.location.reload()
  }

  const dismissUpdateNotice = () => {
    updateDismissed.value = true
    updateReady.value = false
  }

  const clearSyncMessage = () => {
    lastSyncMessage.value = ''
  }

  return {
    isOnline,
    isStandalone,
    isIosSafari,
    hasNativeInstallPrompt,
    canInstallNative,
    showIosInstallHint,
    updateReady: computed(() => updateReady.value && !updateDismissed.value),
    pendingDraftCount,
    syncingDrafts,
    lastSyncMessage,
    promptInstall,
    dismissInstallPrompt,
    dismissUpdateNotice,
    applyAppUpdate,
    refreshPendingDraftCount,
    syncPendingNoteDrafts,
    clearSyncMessage
  }
}
