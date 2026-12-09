export function isSurfaceVisible(element: HTMLElement) {
  const style = getComputedStyle(element)
  return element.getClientRects().length > 0 && style.visibility !== 'hidden' && style.display !== 'none'
}

/** The launcher and its panel must agree on which dialog is in front, including stacked readers. */
export function topVisibleDialog() {
  let element: HTMLElement | null = null
  let zIndex = 0
  for (const dialog of document.querySelectorAll<HTMLElement>('.el-drawer, .el-dialog')) {
    if (dialog.classList.contains('search-palette') || !isSurfaceVisible(dialog)) continue
    const layer = Number(getComputedStyle(dialog.closest('.el-overlay') || dialog).zIndex) || 0
    if (!element || layer >= zIndex) {
      element = dialog
      zIndex = layer
    }
  }
  return { element, zIndex }
}
