import {
  constants, createCipheriv, createDecipheriv, generateKeyPairSync,
  privateDecrypt, publicEncrypt, randomBytes,
} from 'node:crypto'
import { readFileSync, writeFileSync } from 'node:fs'

// RSA-OAEP (3072 бит) защищает одноразовый ключ AES-256-GCM.
// Формат файла: 384 байта зашифрованного ключа, 12 байт IV, 16 байт тега, зашифрованный APK.
const wrappedKeyBytes = 384
const ivBytes = 12
const tagBytes = 16
const headerBytes = wrappedKeyBytes + ivBytes + tagBytes
const [action, first, second, third] = process.argv.slice(2)
const rsaOptions = key => ({
  key: readFileSync(key),
  padding: constants.RSA_PKCS1_OAEP_PADDING,
  oaepHash: 'sha256',
})

if (action === 'generate' && first && second && !third) {
  const { publicKey, privateKey } = generateKeyPairSync('rsa', {
    modulusLength: wrappedKeyBytes * 8,
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
  })
  writeFileSync(first, privateKey, { mode: 0o600, flag: 'wx' })
  writeFileSync(second, publicKey, { flag: 'wx' })
} else if (action === 'encrypt' && first && second && third) {
  const secret = randomBytes(32)
  const wrapped = publicEncrypt(rsaOptions(first), secret)
  if (wrapped.length !== wrappedKeyBytes) throw new Error('Требуется ключ RSA 3072 бит')
  const iv = randomBytes(ivBytes)
  const cipher = createCipheriv('aes-256-gcm', secret, iv)
  const ciphertext = Buffer.concat([cipher.update(readFileSync(second)), cipher.final()])
  writeFileSync(third, Buffer.concat([wrapped, iv, cipher.getAuthTag(), ciphertext]), { flag: 'wx' })
} else if (action === 'decrypt' && first && second && third) {
  const input = readFileSync(second)
  if (input.length <= headerBytes) throw new Error('Повреждён зашифрованный APK')
  const ivEnd = wrappedKeyBytes + ivBytes
  const secret = privateDecrypt(rsaOptions(first), input.subarray(0, wrappedKeyBytes))
  const decipher = createDecipheriv('aes-256-gcm', secret, input.subarray(wrappedKeyBytes, ivEnd))
  decipher.setAuthTag(input.subarray(ivEnd, headerBytes))
  const apk = Buffer.concat([decipher.update(input.subarray(headerBytes)), decipher.final()])
  writeFileSync(third, apk, { flag: 'wx' })
} else {
  throw new Error('generate PRIVATE PUBLIC | encrypt PUBLIC APK OUTPUT | decrypt PRIVATE ENCRYPTED APK')
}
