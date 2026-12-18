package com.nabd.tv

/** Browser half of the pairing handshake. No WebCrypto: the phone page is plain HTTP, which is not a secure context. */
internal object PairingScript {
    const val js = """
function mul(a, b) {
  var p = 0, i
  for (i = 0; i < 8; i++) {
    if (b & 1) p ^= a
    a = (a << 1) ^ ((a & 128) ? 27 : 0)
    a &= 255
    b >>= 1
  }
  return p & 255
}
function buildSbox() {
  var s = new Uint8Array(256), a, x, result, base, exp, y
  for (a = 0; a < 256; a++) {
    x = 0
    if (a !== 0) {
      result = 1
      base = a
      exp = 254
      while (exp) {
        if (exp & 1) result = mul(result, base)
        base = mul(base, base)
        exp >>= 1
      }
      x = result
    }
    y = x
    y ^= ((x << 1) | (x >>> 7)) & 255
    y ^= ((x << 2) | (x >>> 6)) & 255
    y ^= ((x << 3) | (x >>> 5)) & 255
    y ^= ((x << 4) | (x >>> 4)) & 255
    s[a] = (y ^ 99) & 255
  }
  return s
}
var SBOX = buildSbox()
function expandKey(key) {
  var w = new Uint8Array(240), bytes = 32, rcon = 1, t, a0
  w.set(key)
  while (bytes < 240) {
    t = [w[bytes - 4], w[bytes - 3], w[bytes - 2], w[bytes - 1]]
    if (bytes % 32 === 0) {
      a0 = t[0]
      t[0] = SBOX[t[1]] ^ rcon
      t[1] = SBOX[t[2]]
      t[2] = SBOX[t[3]]
      t[3] = SBOX[a0]
      rcon = mul(rcon, 2)
    } else if (bytes % 32 === 16) {
      t[0] = SBOX[t[0]]
      t[1] = SBOX[t[1]]
      t[2] = SBOX[t[2]]
      t[3] = SBOX[t[3]]
    }
    w[bytes] = w[bytes - 32] ^ t[0]; bytes++
    w[bytes] = w[bytes - 32] ^ t[1]; bytes++
    w[bytes] = w[bytes - 32] ^ t[2]; bytes++
    w[bytes] = w[bytes - 32] ^ t[3]; bytes++
  }
  return w
}
function encryptBlock(input, w) {
  var s = input.slice(), round, i, t, c, a0, a1, a2, a3, off
  for (i = 0; i < 16; i++) s[i] ^= w[i]
  for (round = 1; round <= 14; round++) {
    for (i = 0; i < 16; i++) s[i] = SBOX[s[i]]
    t = s.slice()
    s[1] = t[5]; s[5] = t[9]; s[9] = t[13]; s[13] = t[1]
    s[2] = t[10]; s[6] = t[14]; s[10] = t[2]; s[14] = t[6]
    s[3] = t[15]; s[7] = t[3]; s[11] = t[7]; s[15] = t[11]
    if (round !== 14) {
      for (c = 0; c < 4; c++) {
        i = c * 4
        a0 = s[i]; a1 = s[i + 1]; a2 = s[i + 2]; a3 = s[i + 3]
        s[i] = mul(a0, 2) ^ mul(a1, 3) ^ a2 ^ a3
        s[i + 1] = a0 ^ mul(a1, 2) ^ mul(a2, 3) ^ a3
        s[i + 2] = a0 ^ a1 ^ mul(a2, 2) ^ mul(a3, 3)
        s[i + 3] = mul(a0, 3) ^ a1 ^ a2 ^ mul(a3, 2)
      }
    }
    off = round * 16
    for (i = 0; i < 16; i++) s[i] ^= w[off + i]
  }
  return s
}
function bit(buf, i) { return (buf[i >>> 3] >>> (7 - (i & 7))) & 1 }
function gfMul128(x, y) {
  var z = new Uint8Array(16), v = y.slice(), i, j, lsb, carry, b
  for (i = 0; i < 128; i++) {
    if (bit(x, i)) for (j = 0; j < 16; j++) z[j] ^= v[j]
    lsb = v[15] & 1
    carry = 0
    for (j = 0; j < 16; j++) {
      b = v[j]
      v[j] = ((b >>> 1) | carry) & 255
      carry = (b & 1) << 7
    }
    if (lsb) v[0] ^= 225
  }
  return z
}
function ghash(h, ct) {
  var y = new Uint8Array(16), i, j, idx, len, bits, hi, lo
  for (i = 0; i < ct.length; i += 16) {
    for (j = 0; j < 16; j++) {
      idx = i + j
      if (idx < ct.length) y[j] ^= ct[idx]
    }
    y = gfMul128(y, h)
  }
  len = new Uint8Array(16)
  bits = ct.length * 8
  hi = Math.floor(bits / 4294967296)
  lo = bits >>> 0
  len[8] = (hi >>> 24) & 255
  len[9] = (hi >>> 16) & 255
  len[10] = (hi >>> 8) & 255
  len[11] = hi & 255
  len[12] = (lo >>> 24) & 255
  len[13] = (lo >>> 16) & 255
  len[14] = (lo >>> 8) & 255
  len[15] = lo & 255
  for (j = 0; j < 16; j++) y[j] ^= len[j]
  return gfMul128(y, h)
}
function inc32(b) {
  var i
  for (i = 15; i >= 12; i--) {
    b[i] = (b[i] + 1) & 255
    if (b[i] !== 0) break
  }
}
function aesGcmEncrypt(key, iv, plain) {
  var w = expandKey(key), H, j0, ct, ctr, i, j, n, stream, y, mask, tag, out
  function E(block) { return encryptBlock(block, w) }
  H = E(new Uint8Array(16))
  j0 = new Uint8Array(16)
  j0.set(iv)
  j0[15] = 1
  ct = new Uint8Array(plain.length)
  ctr = j0.slice()
  inc32(ctr)
  for (i = 0; i < plain.length; i += 16) {
    stream = E(ctr)
    n = Math.min(16, plain.length - i)
    for (j = 0; j < n; j++) ct[i + j] = plain[i + j] ^ stream[j]
    inc32(ctr)
  }
  y = ghash(H, ct)
  mask = E(j0)
  tag = new Uint8Array(16)
  for (i = 0; i < 16; i++) tag[i] = y[i] ^ mask[i]
  out = new Uint8Array(12 + ct.length + 16)
  out.set(iv, 0)
  out.set(ct, 12)
  out.set(tag, 12 + ct.length)
  return out
}
function b64e(bytes) {
  var s = '', i, out
  for (i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i])
  out = btoa(s).replace(/\+/g, '-').replace(/\//g, '_')
  while (out.charAt(out.length - 1) === '=') out = out.slice(0, -1)
  return out
}
function b64d(text) {
  var t = String(text).replace(/-/g, '+').replace(/_/g, '/'), pad = t.length % 4, bin, out, i
  if (pad) t += '===='.slice(pad)
  try { bin = atob(t) } catch (e) { return null }
  out = new Uint8Array(bin.length)
  for (i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
  return out
}
function utf8(s) {
  var bin, a, i
  if (window.TextEncoder) return new TextEncoder().encode(s)
  bin = unescape(encodeURIComponent(s))
  a = new Uint8Array(bin.length)
  for (i = 0; i < bin.length; i++) a[i] = bin.charCodeAt(i)
  return a
}
function formBody(form) {
  var parts = [], els = form.elements, i, el
  for (i = 0; i < els.length; i++) {
    el = els[i]
    if (!el.name || el.tagName === 'BUTTON') continue
    parts.push(encodeURIComponent(el.name) + '=' + encodeURIComponent(el.value))
  }
  return parts.join('&')
}
function send(btn) {
  var hash = location.hash.charAt(0) === '#' ? location.hash.slice(1) : '', key, plain, iv, packed, body, xhr, m
  btn.disabled = true
  m = document.getElementById('m')
  key = b64d(hash)
  if (!key || key.length !== 32) {
    m.textContent = 'Open this page from the TV QR code.'
    btn.disabled = false
    return
  }
  plain = utf8(formBody(btn.form))
  iv = new Uint8Array(12)
  crypto.getRandomValues(iv)
  packed = aesGcmEncrypt(key, iv, plain)
  body = b64e(packed)
  xhr = new XMLHttpRequest()
  xhr.open('POST', location.pathname, true)
  xhr.setRequestHeader('Content-Type', 'text/plain')
  xhr.onload = function () {
    if (xhr.status === 200) {
      document.open()
      document.write(xhr.responseText)
      document.close()
    } else {
      m.textContent = xhr.responseText.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim()
      btn.disabled = false
    }
  }
  xhr.onerror = function () {
    m.textContent = 'Could not reach the TV.'
    btn.disabled = false
  }
  xhr.send(body)
}
"""
}
