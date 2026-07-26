const nodeFilter = window.NodeFilter ?? {
  FILTER_ACCEPT: 1,
  FILTER_REJECT: 2,
  FILTER_SKIP: 3,
  SHOW_ALL: 0xffffffff,
  SHOW_ELEMENT: 0x1,
}

Object.defineProperty(globalThis, 'NodeFilter', {
  configurable: true,
  value: nodeFilter,
})
Object.defineProperty(window, 'NodeFilter', {
  configurable: true,
  value: nodeFilter,
})

if (!globalThis.ResizeObserver) {
  class ResizeObserverMock implements ResizeObserver {
    observe() {}
    unobserve() {}
    disconnect() {}
  }

  Object.defineProperty(globalThis, 'ResizeObserver', {
    configurable: true,
    writable: true,
    value: ResizeObserverMock,
  })
  Object.defineProperty(window, 'ResizeObserver', {
    configurable: true,
    writable: true,
    value: ResizeObserverMock,
  })
}

const ensureCspDynamicStylesheet = () => {
  if (!document.querySelector('style[data-qa-csp-test-host="true"]')) {
    const stylesheetHost = document.createElement('style')
    stylesheetHost.dataset.qaCspTestHost = 'true'
    document.head.append(stylesheetHost)
  }
}

beforeEach(ensureCspDynamicStylesheet)

afterEach(async () => {
  cleanup()
  await new Promise<void>((resolve) => window.setTimeout(resolve, 0))
})
import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach } from 'vitest'
