/*
 * 文件用途：按后端 api-decrypt 协议加密被 @ApiEncrypt 标记的 JSON 请求。
 * 文件版本：1.0.0
 * 功能目的：让浏览器登录请求满足服务端的强制加密校验，避免明文 JSON 在进入认证逻辑前被拒绝。
 * 设计思路：每次请求生成独立 AES 密钥；使用 AES-ECB/PKCS7 加密请求体，并用服务端请求解密公钥按 RSA PKCS#1 v1.5 加密 AES 密钥。
 * 实现方法：使用 @noble/ciphers 的 AES-ECB、JSEncrypt 的 RSA PKCS#1 v1.5；请求头 encrypt-key 携带 RSA 密钥密文，请求体携带 Base64 AES 密文。
 * 关键约束：AES 算法与填充必须和服务端 Hutool SecureUtil.aes 一致；公钥必须匹配 application.yml 的 api-decrypt.privateKey，不能误用响应加密 publicKey。
 * 依赖与引用：Docs/规范/开发规范.md；RuoYi-Vue-Plus/ruoyi-admin/src/main/resources/application.yml；RuoYi-Vue-Plus/ruoyi-common/ruoyi-common-encrypt/src/main/java/org/dromara/common/encrypt/filter/DecryptRequestBodyWrapper.java
 * 初始开发人员：JY
 * 初始开发时间：2026-11-26
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 协助）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-26
 * 修改标记：ZY-ERP-20261126-登录加密请求；使登录请求符合服务端 API 解密过滤器契约
 * 最近测试时间：2026-11-26
 * 测试人员：JY（Codex 辅助执行）
 * 测试状态：TypeScript 检查、Vite 生产构建通过；本地后端已验证可解密 AES/RSA 请求并进入账号校验
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261126-登录请求加密修复.md；`pnpm build`；虚构账号仅用于验证请求解密，不验证真实登录
 */
import { ecb } from '@noble/ciphers/aes.js'
import { randomBytes } from '@noble/ciphers/utils.js'
import JSEncrypt from 'jsencrypt'

/**
 * 该密钥是 api-decrypt 请求解密私钥对应的公钥，属于可公开的加密材料。
 * 它不同于 api-decrypt.publicKey（后者用于服务端加密响应，由前端私钥解密）。
 * 如果部署环境轮换了 api-decrypt.privateKey，必须同步轮换这里的公钥。
 */
const REQUEST_ENCRYPTION_PUBLIC_KEY = `-----BEGIN PUBLIC KEY-----
MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDvEDuRIOM3oZPWj9Ukoc5pQklR4PFH6/clnjeFqjDLIgDyQvjxhgqAZQA+E9eD6qu6FsXPmK8djcL+nh3cFHz4pX473jDvO3Sve+8yL3VRQ0n2pRgQ2a01MJsy+WwTZCBYWf0VnLRIvANUoWQgy9vz94q7Va44dg7A1/3ICf+xAwIDAQAB
-----END PUBLIC KEY-----`

const AES_KEY_BYTES = 16
const AES_KEY_ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_'

/** 将字节序列转换成标准 Base64；分段拼接避免大请求时展开运算符超过参数上限。 */
function encodeBase64(bytes: Uint8Array): string {
  let binary = ''
  const chunkSize = 0x8000
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    const chunk = bytes.subarray(offset, Math.min(offset + chunkSize, bytes.length))
    binary += String.fromCharCode(...chunk)
  }
  return btoa(binary)
}

/**
 * 每次请求生成新的 16 字节 ASCII AES 密钥。
 * 用 64 字符表映射随机字节的低 6 位，避免模运算偏差；ASCII 也确保 Java 端 UTF-8 字节长度固定为 16。
 */
function createAesKey(): string {
  const bytes = randomBytes(AES_KEY_BYTES)
  return Array.from(bytes, (byte) => AES_KEY_ALPHABET[byte & 0x3f]).join('')
}

/**
 * 加密一个 JSON 请求对象，返回需放入 HTTP 头和请求体的两段密文。
 * 只有服务端收到 `encrypt-key` 头后才会解密请求体；缺失密钥头会在业务认证前被拒绝。
 */
export function encryptApiRequest(payload: unknown): { encryptedKey: string; encryptedBody: string } {
  if (typeof globalThis.crypto?.getRandomValues !== 'function' || typeof btoa !== 'function') {
    throw new Error('当前浏览器不支持登录请求加密')
  }

  const serialized = JSON.stringify(payload)
  if (serialized === undefined) {
    throw new Error('登录请求内容无法序列化')
  }

  const aesKey = createAesKey()
  const aesKeyBytes = new TextEncoder().encode(aesKey)
  const plaintextBytes = new TextEncoder().encode(serialized)
  // Noble 的 ECB 默认执行 PKCS#7 填充，和 Java AES/ECB/PKCS5Padding 的 AES 块行为兼容。
  const encryptedBytes = ecb(aesKeyBytes).encrypt(plaintextBytes)

  // 服务端先 RSA 解出 Base64(AES密钥)，再 Base64 解码得到 AES 原始密码字符串。
  const rsa = new JSEncrypt()
  rsa.setPublicKey(REQUEST_ENCRYPTION_PUBLIC_KEY)
  const encryptedKey = rsa.encrypt(encodeBase64(aesKeyBytes))
  if (!encryptedKey) {
    throw new Error('登录请求加密失败，请联系管理员检查 API 加密公钥配置')
  }

  return {
    encryptedKey,
    encryptedBody: encodeBase64(encryptedBytes),
  }
}
