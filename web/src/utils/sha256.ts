const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
])

function rotr(value: number, count: number): number {
  return (value >>> count) | (value << (32 - count))
}

export class Sha256Stream {
  private h = new Uint32Array([0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19])
  private buffer = new Uint8Array(64)
  private bufferLen = 0
  private length = 0
  private w = new Uint32Array(64)

  update(input: Uint8Array): void {
    this.length += input.length
    let offset = 0
    if (this.bufferLen > 0) {
      const need = Math.min(64 - this.bufferLen, input.length)
      this.buffer.set(input.subarray(0, need), this.bufferLen)
      this.bufferLen += need
      offset += need
      if (this.bufferLen === 64) {
        this.compress(this.buffer, 0)
        this.bufferLen = 0
      }
    }
    while (offset + 64 <= input.length) {
      this.compress(input, offset)
      offset += 64
    }
    if (offset < input.length) {
      this.buffer.set(input.subarray(offset), 0)
      this.bufferLen = input.length - offset
    }
  }

  private compress(data: Uint8Array, offset: number): void {
    const w = this.w
    for (let i = 0; i < 16; i++) {
      const p = offset + i * 4
      w[i] = ((data[p] << 24) | (data[p + 1] << 16) | (data[p + 2] << 8) | data[p + 3]) >>> 0
    }
    for (let i = 16; i < 64; i++) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3)
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10)
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0
    }
    let a = this.h[0]
    let b = this.h[1]
    let c = this.h[2]
    let d = this.h[3]
    let e = this.h[4]
    let f = this.h[5]
    let g = this.h[6]
    let h = this.h[7]
    for (let i = 0; i < 64; i++) {
      const s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)
      const ch = (e & f) ^ (~e & g)
      const temp1 = (h + s1 + ch + K[i] + w[i]) >>> 0
      const s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)
      const maj = (a & b) ^ (a & c) ^ (b & c)
      const temp2 = (s0 + maj) >>> 0
      h = g
      g = f
      f = e
      e = (d + temp1) >>> 0
      d = c
      c = b
      b = a
      a = (temp1 + temp2) >>> 0
    }
    this.h[0] = (this.h[0] + a) >>> 0
    this.h[1] = (this.h[1] + b) >>> 0
    this.h[2] = (this.h[2] + c) >>> 0
    this.h[3] = (this.h[3] + d) >>> 0
    this.h[4] = (this.h[4] + e) >>> 0
    this.h[5] = (this.h[5] + f) >>> 0
    this.h[6] = (this.h[6] + g) >>> 0
    this.h[7] = (this.h[7] + h) >>> 0
  }

  digest(): string {
    const bitLen = this.length * 8
    const hi = Math.floor(bitLen / 0x100000000)
    const lo = bitLen % 0x100000000
    const padding = new Uint8Array(((55 - this.length) % 64 + 64) % 64 + 9)
    padding[0] = 0x80
    const view = new DataView(padding.buffer)
    view.setUint32(padding.length - 8, hi)
    view.setUint32(padding.length - 4, lo)
    this.update(padding)
    let hex = ''
    for (let i = 0; i < 8; i++) hex += this.h[i].toString(16).padStart(8, '0')
    return hex
  }
}

export async function sha256File(file: File, onProgress?: (percent: number) => void): Promise<string> {
  const hash = new Sha256Stream()
  const chunkSize = 8 * 1024 * 1024
  let offset = 0
  while (offset < file.size) {
    const slice = file.slice(offset, Math.min(offset + chunkSize, file.size))
    hash.update(new Uint8Array(await slice.arrayBuffer()))
    offset += chunkSize
    onProgress?.(Math.min(100, Math.round((offset / file.size) * 100)))
    await new Promise((resolve) => setTimeout(resolve, 0))
  }
  return hash.digest()
}