import 'fake-indexeddb/auto'
import { webcrypto } from 'node:crypto'
if (!globalThis.crypto?.randomUUID) globalThis.crypto = webcrypto
globalThis.window = globalThis.window || { addEventListener() {} }
Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })
