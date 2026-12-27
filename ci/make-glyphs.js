// Makes the map's Yoder Sans glyphs in app/src/main/assets/fonts. Run by hand when the font changes:
//   npm install fontnik
//   node ci/make-glyphs.js <yoder-sans>/fonts/ttf <unzipped test_data.zip>/fonts
// Characters Yoder Sans lacks are filled from Open Sans, so place names have no holes. Only the ranges
// holding Yoder Sans characters are written; the build takes every other range from Open Sans as it is.
const fs = require('fs')
const path = require('path')
const fontnik = require('fontnik')

const [ttfDir, openDir] = process.argv.slice(2)
const out = path.join(__dirname, '../app/src/main/assets/fonts')
const STYLES = [['Regular', 'Regular', 'Regular'], ['Strong', 'Strong', 'Bold'], ['Oblique', 'Oblique', 'Italic']]

// Just enough protobuf: a message is a list of [field, value] with its bytes kept as they are.
function varint(buf, at) {
  let value = 0, scale = 1, byte
  do { byte = buf[at++]; value += (byte & 127) * scale; scale *= 128 } while (byte & 128)
  return [value, at]
}
function fields(buf) {
  const found = []
  for (let at = 0; at < buf.length;) {
    let key, value
    ;[key, at] = varint(buf, at)
    if ((key & 7) === 2) {
      let length
      ;[length, at] = varint(buf, at)
      value = buf.subarray(at, at += length)
    } else {
      ;[value, at] = varint(buf, at)
    }
    found.push([key >> 3, value])
  }
  return found
}
function encode(value) {
  const bytes = []
  do { bytes.push(value % 128 + (value >= 128 ? 128 : 0)); value = Math.floor(value / 128) } while (value)
  return Buffer.from(bytes)
}
const bytes = (field, value) => Buffer.concat([encode(field * 8 + 2), encode(value.length), value])
const stack = (pbf) => fields(pbf).find(([field]) => field === 1)?.[1] ?? Buffer.alloc(0)
const glyphs = (pbf) => new Map(fields(stack(pbf)).filter(([field]) => field === 3)
  .map(([, glyph]) => [fields(glyph).find(([field]) => field === 1)[1], glyph]))

const range = (font, start) => new Promise((resolve, reject) =>
  fontnik.range({ font, start, end: start + 255 }, (error, pbf) => (error ? reject(error) : resolve(pbf))))

async function main() {
  for (const [style, file, open] of STYLES) {
    const font = fs.readFileSync(path.join(ttfDir, `YoderSans-${file}.ttf`))
    const name = `Yoder Sans ${style}`
    const dir = path.join(out, name)
    fs.mkdirSync(dir, { recursive: true })
    for (let start = 0; start < 65536; start += 256) {
      const ours = glyphs(await range(font, start))
      if (ours.size === 0) continue
      const span = `${start}-${start + 255}`
      const fallback = path.join(openDir, `Open Sans ${open}`, `${span}.pbf`)
      const all = new Map([...(fs.existsSync(fallback) ? glyphs(fs.readFileSync(fallback)) : []), ...ours])
      const body = [bytes(1, Buffer.from(name)), bytes(2, Buffer.from(span)),
        ...[...all.keys()].sort((a, b) => a - b).map((id) => bytes(3, all.get(id)))]
      fs.writeFileSync(path.join(dir, `${span}.pbf`), bytes(1, Buffer.concat(body)))
    }
  }
}
main()
