// Raw DEFLATE (RFC 1951) with a preset dictionary, for the store worker's `body_line`: the browser's
// own DecompressionStream takes no dictionary. The app's Kotlin twin is PureInflate.kt.

const LENGTH_BASE = [3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258];
const LENGTH_EXTRA = [0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0];
const DIST_BASE = [1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577];
const DIST_EXTRA = [0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13];
const CODE_ORDER = [16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15];
/** Codes up to this length are found with one look; longer ones, rare, bit by bit. */
const LOOK = 10;

/** `look`: symbol << 4 | length for the next LOOK bits (0 for a longer code); `count` and `symbol` as in canonical decoding. */
function huffman(lengths) {
  const count = new Uint16Array(16);
  for (const length of lengths) count[length]++;
  count[0] = 0;
  const offsets = new Uint16Array(16);
  const next = new Uint16Array(16);
  for (let n = 1, code = 0; n < 16; n++) {
    if (n > 1) offsets[n] = offsets[n - 1] + count[n - 1];
    code = (code + count[n - 1]) << 1;
    next[n] = code;
  }
  const symbol = new Uint16Array(lengths.length);
  const look = new Uint16Array(1 << LOOK);
  for (let s = 0; s < lengths.length; s++) {
    const length = lengths[s];
    if (!length) continue;
    symbol[offsets[length]++] = s;
    const code = next[length]++;
    if (length > LOOK) continue;
    // The stream gives a code its highest bit first, so it is looked up mirrored.
    let mirrored = 0;
    for (let i = 0; i < length; i++) mirrored |= ((code >> i) & 1) << (length - 1 - i);
    for (let at = mirrored; at < look.length; at += 1 << length) look[at] = (s << 4) | length;
  }
  return { count, symbol, look };
}

const FIXED_LITERALS = huffman(Uint8Array.from({ length: 288 }, (_, i) => (i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8)));
const FIXED_DISTANCES = huffman(new Uint8Array(30).fill(5));

export function inflateRaw(input, dictionary) {
  const base = dictionary ? dictionary.length : 0;
  let out = new Uint8Array(base + Math.max(1024, input.length * 6));
  if (base) out.set(dictionary);
  let n = base;
  let pos = 0;
  let buffer = 0;
  let held = 0;

  const fill = (need) => {
    while (held < need && pos < input.length) { buffer |= input[pos++] << held; held += 8; }
  };
  const bits = (need) => {
    if (!need) return 0;
    fill(need);
    if (held < need) throw new Error('truncated deflate stream');
    const value = buffer & ((1 << need) - 1);
    buffer >>>= need;
    held -= need;
    return value;
  };
  const decode = (table) => {
    fill(15);
    const found = table.look[buffer & ((1 << LOOK) - 1)];
    const length = found & 15;
    if (length) {
      if (length > held) throw new Error('truncated deflate stream');
      buffer >>>= length;
      held -= length;
      return found >> 4;
    }
    for (let l = 1, code = 0, first = 0, index = 0; l < 16; l++) {
      code |= bits(1);
      const count = table.count[l];
      if (code - count < first) return table.symbol[index + code - first];
      index += count;
      first = (first + count) << 1;
      code <<= 1;
    }
    throw new Error('invalid deflate code');
  };
  const room = (extra) => {
    if (n + extra <= out.length) return;
    const larger = new Uint8Array(Math.max(out.length * 2, n + extra));
    larger.set(out.subarray(0, n));
    out = larger;
  };
  const codes = (literals, distances) => {
    for (;;) {
      const symbol = decode(literals);
      if (symbol < 256) {
        room(1);
        out[n++] = symbol;
      } else if (symbol === 256) return;
      else {
        const l = symbol - 257;
        if (l > 28) throw new Error('invalid deflate length');
        const length = LENGTH_BASE[l] + bits(LENGTH_EXTRA[l]);
        const d = decode(distances);
        if (d > 29) throw new Error('invalid deflate distance');
        const distance = DIST_BASE[d] + bits(DIST_EXTRA[d]);
        if (distance > n) throw new Error('deflate distance too far back');
        room(length);
        for (let from = n - distance, end = n + length; n < end;) out[n++] = out[from++];
      }
    }
  };

  for (let last = 0; !last;) {
    last = bits(1);
    const kind = bits(2);
    if (kind === 0) {
      // To the byte boundary; whole bytes already taken into the buffer go back.
      pos -= held >> 3;
      buffer = 0;
      held = 0;
      const length = input[pos] | (input[pos + 1] << 8);
      pos += 4;
      if (!(pos + length <= input.length)) throw new Error('truncated deflate stream');
      room(length);
      out.set(input.subarray(pos, pos + length), n);
      pos += length;
      n += length;
    } else if (kind === 1) codes(FIXED_LITERALS, FIXED_DISTANCES);
    else if (kind === 2) {
      const literals = bits(5) + 257;
      const distances = bits(5) + 1;
      const order = new Uint8Array(19);
      for (let i = 0, count = bits(4) + 4; i < count; i++) order[CODE_ORDER[i]] = bits(3);
      const table = huffman(order);
      const lengths = new Uint8Array(literals + distances);
      for (let i = 0; i < lengths.length;) {
        const symbol = decode(table);
        if (symbol < 16) { lengths[i++] = symbol; continue; }
        if (symbol === 16 && !i) throw new Error('invalid deflate lengths');
        const value = symbol === 16 ? lengths[i - 1] : 0;
        const end = i + (symbol === 16 ? 3 + bits(2) : symbol === 17 ? 3 + bits(3) : 11 + bits(7));
        if (end > lengths.length) throw new Error('invalid deflate lengths');
        while (i < end) lengths[i++] = value;
      }
      codes(huffman(lengths.subarray(0, literals)), huffman(lengths.subarray(literals)));
    } else throw new Error('invalid deflate block type');
  }
  return out.subarray(base, n);
}
