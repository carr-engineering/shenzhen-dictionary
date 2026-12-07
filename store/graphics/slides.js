// Store listing graphics: what each image shows and says.
// template.html draws one image from this file; render.sh writes them all as PNG.
//
// A capture is a raw device screenshot saved at
//   captures/<locale>/<form>/<slide id>.png        (first shot)
//   captures/<locale>/<form>/<slide id>-b.png      (second shot, hero only)
// Until that file exists the template draws a placeholder with the brief below.

window.LISTING = {
  // Output size of each store image, the device frame drawn in it, and the size of a raw capture.
  forms: {
    phone:    { w: 1080, h: 1920, device: 'phone',   capture: '1080 × 2400 (9:20), portrait' },
    tablet7:  { w: 1080, h: 1920, device: 'tablet7', capture: '1200 × 1920 (10:16), portrait' },
    tablet10: { w: 2560, h: 1440, device: 'tablet10', capture: '2560 × 1600 (16:10), landscape' },
    desktop:  { w: 2560, h: 1440, device: 'laptop',  capture: '1920 × 1080 (16:9), landscape' },
    // Foldables: Play asks for one 1:1 and one 4:3 image of the unfolded screen and one 10:16 of the outer screen.
    // Each slide picks one of these three shapes (see `foldable` below).
    'fold-square': { w: 2160, h: 2160, zoom: 2, device: 'foldopen',   capture: '2208 × 1840 (6:5), unfolded' },
    'fold-wide':   { w: 2560, h: 1920, device: 'foldopen',   capture: '2208 × 1840 (6:5), unfolded' },
    'fold-outer':  { w: 1080, h: 1728, device: 'foldclosed', capture: '1080 × 2092, folded outer screen' },
    feature:  { w: 1024, h: 500 },
    // App Store sizes. Drawn at the 1080 px design width of the Play portrait images and zoomed to the
    // exact pixel size Apple asks for; the hero's second phone is the iPhone capture.
    iphone:      { w: 1206, h: 2622, zoom: 1206 / 1080, device: 'iphone',    phone: 'iphone', capture: '1206 × 2622, iPhone 17 Pro, portrait' },
    ipad13:      { w: 2064, h: 2752, zoom: 2064 / 1080, device: 'ipad',      phone: 'iphone', capture: '2064 × 2752, iPad Pro 13-inch, portrait' },
    // The Duo's outer display is landscape by nature: in portrait iOS keeps a status column down its right edge.
    // Its image is drawn at the 2560 px design width of the landscape images.
    // The Duo's first image shows it folded and open: `pair` is the other display's capture.
    'duo-outer': { w: 2034, h: 1398, zoom: 2034 / 2560, device: 'duoouter',  pair: { form: 'duo-inner', slide: '05-sentence' }, capture: '2034 × 1398, iPhone Duo outer display, landscape' },
    'duo-inner': { w: 2007, h: 2853, zoom: 2007 / 1080, device: 'duoinner',  pair: { form: 'duo-outer', slide: '03-voice' }, capture: '2007 × 2853, iPhone Duo inner display' },
  },

  // Order is the order in the store. `theme` is the image background; each shot names the app theme to capture in.
  slides: [
    { id: '01-hero', theme: 'light', glyph: '典', shots: [
      { theme: 'light', brief: 'Search home, Mandarin mode: empty search field, Word of the Day card.' },
      { theme: 'dark', from: 'phone', brief: 'Entry for 多謝 in Cantonese mode: Jyutping, tone colours on.' },
    ] },
    { id: '02-ocr', theme: 'light', glyph: '拍', shots: [
      { theme: 'light', brief: 'OCR review of a street sign or menu photo: recognised text, one word selected.' },
    ] },
    { id: '03-voice', theme: 'dark', glyph: '听', shots: [
      { theme: 'dark', brief: 'Voice while listening: a few lines of transcript, one word selected.' },
    ] },
    { id: '04-search', theme: 'light', glyph: '查', shots: [
      { theme: 'light', brief: 'Search results for “wxhn”: the combination 我 喜欢 你 on top, matches below.' },
    ] },
    { id: '05-sentence', theme: 'dark', glyph: '句', shots: [
      { theme: 'dark', brief: 'Search with the sentence 我想去深圳湾公园看日落: passage card, one character selected, word choices open.' },
    ] },
    { id: '06-entry', theme: 'light', glyph: '字', shots: [
      { theme: 'light', brief: 'Entry for 深圳市, Dict tab: definitions and the Parts section with a part highlighted.' },
    ] },
    { id: '07-strokes', theme: 'dark', glyph: '写', shots: [
      { theme: 'dark', brief: 'Entry for 深圳市, Strokes tab in Practice: a few strokes drawn, the next one being traced.' },
    ] },
    { id: '08-hsk', theme: 'light', glyph: '考', shots: [
      { theme: 'light', brief: 'HSK, Words view: the “HSK 1 (300)” header and grid, tone colours on.' },
    ] },
  ],

  // Shape of each foldable image, in slide order. Captures go in captures/<locale>/foldable/.
  foldable: ['fold-square', 'fold-wide', 'fold-outer', 'fold-wide', 'fold-outer', 'fold-wide', 'fold-outer', 'fold-wide'],

  // Feature graphic (1024 × 500) reuses the two phone captures of the hero slide.
  feature: { theme: 'light', shots: [
    { theme: 'light', slide: '01-hero', suffix: '' },
    { theme: 'dark', slide: '01-hero', suffix: '-b' },
  ] },

  // Captions per locale. A line break in a title is written as \n.
  copy: {
    'en-US': {
      name: 'Shenzhen Dictionary',
      feature: { title: 'Every moment is\na Chinese lesson', sub: 'Free, open-source dictionary for Mandarin and Cantonese' },
      '01-hero': { title: 'Every moment is\na Chinese lesson',
        sub: 'Read the signs around you, catch what people say, and take apart any sentence. Free, open source, works offline.' },
      '02-ocr': { title: 'Read the signs\naround you',
        sub: 'Menus, street signs, packaging: point the camera or open a photo, then tap any word.' },
      '03-voice': { title: 'Subtitles for\nreal life',
        sub: 'Live transcription on your device. New word in a meeting? Tap it to look it up.' },
      '04-search': { title: 'Heard it, but\nnot so clearly?',
        sub: 'Type the sounds you caught, no tones needed, even just initials: “wxhn” finds 我喜欢你.' },
      '05-sentence': { title: 'Understand any\nsentence',
        sub: 'Text is split into words. Tap a word, or any character inside it, to see what it means.' },
      '06-entry': { title: 'Every word,\ntaken apart',
        sub: 'Meanings, audio and examples, plus the parts each character is built from.' },
      '07-strokes': { title: 'Learn the strokes.\nThen draw them.',
        sub: 'Stroke-order animation and guided practice for every character.' },
      '08-hsk': { title: 'The whole new HSK,\nlevel by level',
        sub: 'All 11,000 words and 3,088 characters of the 2026 HSK 3.0 syllabus.' },
    },
  },
};
