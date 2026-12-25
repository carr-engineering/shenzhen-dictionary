// Store listing graphics: what each image shows and says.
// template.html draws one image from this file; render.sh writes them all as PNG.
//
// A capture is a raw device screenshot saved at
//   captures/<locale>/<form>/<slide id>.png        (first shot)
//   captures/<locale>/<form>/<slide id>-b.png      (second shot, of the hero and the widgets)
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
    'duo-outer': { w: 2034, h: 1398, zoom: 2034 / 2560, device: 'duoouter',  pair: { form: 'duo-inner', slide: 'sentence' }, capture: '2034 × 1398, iPhone Duo outer display, landscape' },
    'duo-inner': { w: 2007, h: 2853, zoom: 2007 / 1080, device: 'duoinner',  pair: { form: 'duo-outer', slide: 'voice' }, capture: '2007 × 2853, iPhone Duo inner display' },
  },

  // The images of each store, in order. The App Store takes ten a device, Google Play eight.
  order: {
    appstore: ['hero', 'widgets', 'english', 'ocr', 'voice', 'search', 'sentence', 'entry', 'strokes', 'hsk'],
    play: ['hero', 'widgets', 'english', 'ocr', 'voice', 'sentence', 'entry', 'hsk'],
  },

  // What each image is made of. `theme` is the image background; each shot names the app theme to capture in.
  slides: [
    { id: 'hero', theme: 'light', glyph: '典', shots: [
      { theme: 'light', brief: 'Search home, Mandarin mode: empty search field, Word of the Day card.' },
      { theme: 'dark', from: 'phone', brief: 'Entry for 多謝 in Cantonese mode: Jyutping, tone colours on.' },
    ] },
    // The widgets. On an iPhone the first shot is the Lock Screen and the second the Home Screen; other Apple devices
    // show their own Home Screen with the iPhone's Lock Screen over it, and Android has
    // two Home Screens, each in the colours of its wallpaper.
    { id: 'widgets', theme: 'light', glyph: '日', shots: [
      { theme: 'light', brief: 'Lock Screen (iPhone) or Home Screen (everything else) with the HSK word widgets.' },
      { theme: 'light', from: 'phone', brief: 'Home Screen (iPhone) with the medium and small word widgets and Random word.' },
    ] },
    { id: 'english', theme: 'light', glyph: '英', shots: [
      { theme: 'light', brief: 'The English word “book”: numbered Chinese meanings with pinyin and tone colours.' },
    ] },
    { id: 'ocr', theme: 'light', glyph: '拍', shots: [
      { theme: 'light', brief: 'OCR review of a street sign or menu photo: recognised text, one word selected.' },
    ] },
    { id: 'voice', theme: 'dark', glyph: '听', shots: [
      { theme: 'dark', brief: 'Voice while listening: a few lines of transcript, one word selected.' },
    ] },
    { id: 'search', theme: 'light', glyph: '查', shots: [
      { theme: 'light', brief: 'Search results for “nh”: 你好 and the other words with those initials.' },
    ] },
    { id: 'sentence', theme: 'dark', glyph: '句', shots: [
      { theme: 'dark', brief: 'Search with the sentence 我想去深圳湾公园看日落: passage card, one character selected, word choices open.' },
    ] },
    { id: 'entry', theme: 'light', glyph: '字', shots: [
      { theme: 'light', brief: 'Entry for 深圳市, Dict tab: definitions and the Parts section with a part highlighted.' },
    ] },
    { id: 'strokes', theme: 'dark', glyph: '写', shots: [
      { theme: 'dark', brief: 'Entry for 深圳市, Strokes tab in Practice: a few strokes drawn, the next one being traced.' },
    ] },
    // The HSK image shows two captures: the words, and over them the grammar lesson. `slide` names the second one's file.
    { id: 'hsk', theme: 'light', glyph: '考', shots: [
      { theme: 'light', brief: 'HSK, Words view: the “HSK 1 (300)” header and grid, tone colours on.' },
      { theme: 'dark', from: 'phone', slide: 'grammar', brief: 'The lesson “Expressing completion with 了”: patterns and the start of the explanation.' },
    ] },
  ],

  // Shape of each foldable image, in slide order. Captures go in captures/<locale>/foldable/.
  foldable: ['fold-square', 'fold-wide', 'fold-wide', 'fold-wide', 'fold-outer', 'fold-outer', 'fold-wide', 'fold-wide'],

  // Feature graphic (1024 × 500) reuses the two phone captures of the hero slide.
  feature: { theme: 'light', shots: [
    { theme: 'light', slide: 'hero', suffix: '' },
    { theme: 'dark', slide: 'hero', suffix: '-b' },
  ] },

  // The Chinese images are for people learning English: posters that ask what they would ask, then the answer.
  // This takes the place of the same names above for zh-Hans and zh-Hant.
  chinese: {
    order: {
      appstore: ['say', 'voice', 'pronounce', 'ocr', 'reading', 'phrases', 'widgets', 'home'],
      play: ['say', 'voice', 'pronounce', 'ocr', 'reading', 'phrases', 'widgets', 'home'],
    },
    slides: [
      { id: 'say', theme: 'red', shots: [
        { theme: 'light', brief: 'Search results for 靠谱.' },
        { theme: 'light', from: 'phone', slide: 'say-b', brief: 'The English word “reliable”.' },
      ] },
      { id: 'voice', theme: 'ink', shots: [{ theme: 'dark', brief: 'Voice in English: three lines of a meeting, “deadline” selected.' }] },
      { id: 'pronounce', theme: 'cream', shots: [{ theme: 'light', brief: 'The English word “comfortable”.' }] },
      { id: 'ocr', theme: 'red', shots: [{ theme: 'light', brief: 'Photo of an English menu, “beetroot” selected.' }] },
      { id: 'reading', theme: 'ink', shots: [{ theme: 'dark', brief: 'Reading: an English email, “invoice” selected.' }] },
      { id: 'phrases', theme: 'cream', shots: [{ theme: 'light', brief: 'The English word “attention” with its phrases.' }] },
      { id: 'widgets', theme: 'red', shots: [
        { theme: 'light', brief: 'Lock Screen (iPhone) or Home Screen (everything else) with the word widgets.' },
        { theme: 'light', from: 'phone', brief: 'Home Screen (iPhone) with the word widgets and Random word.' },
      ] },
      { id: 'home', theme: 'ink', shots: [{ theme: 'light', brief: 'Search home with the Word of the Day.' }] },
    ],
    foldable: ['fold-square', 'fold-outer', 'fold-wide', 'fold-wide', 'fold-outer', 'fold-wide', 'fold-wide', 'fold-wide'],
    feature: { theme: 'red', shots: [
      { theme: 'light', slide: 'say', suffix: '' },
      { theme: 'light', slide: 'say', suffix: '-b' },
    ] },
  },

  // Captions per locale. A line break in a title is written as \n. A Chinese one has the big word, the question (q),
  // the answer and a small note beside it.
  copy: {
    'zh-Hans': {
      feature: { title: '靠谱', q: '英语怎么说？', answer: 'reliable', sub: '免费开源 · 没有广告 · 没网也能查' },
      say: { title: '靠谱', q: '英语怎么说？', answer: 'reliable',
        sub: '输入中文，马上知道英文怎么说、怎么读。', tags: ['免费开源', '没有广告', '没网也能查'] },
      voice: { title: '没听清', q: '刚才那个词是什么？', answer: 'deadline', note: '截止日期', sub: '英语实时转写，点一下生词看中文。' },
      pronounce: { title: '怎么读', q: '这个词你读对了吗？', answer: 'comfortable', note: '/ˈkʌmfətəbl/', sub: '点喇叭听发音，音标就在旁边。' },
      ocr: { title: '看不懂', q: '菜单上写的是什么？', answer: 'beetroot', note: '甜菜根', sub: '拍菜单、路牌、说明书，点词就查。' },
      reading: { title: '太长了', q: '客户到底要什么？', answer: 'invoice', note: '发票', sub: '整段粘贴进来，每个词都能点开看。' },
      phrases: { title: '怎么搭配', q: 'attention 前面用哪个动词？', answer: 'pay attention', note: '专心', sub: '常用词组和词形变化，一页看全。' },
      widgets: { title: '抬眼学', q: '每天都有新词', answer: 'happy', note: '快乐', sub: '选好级别，锁屏和主屏幕上就能学。',
        play: '选好级别，主屏幕上就能学，颜色随壁纸变。' },
      home: { title: '不打扰', q: '查词，就只是查词', answer: '没有广告', note: '没有会员', sub: '免费开源，不用注册，没网也能查。' },
    },
    'zh-Hant': {
      feature: { title: '靠譜', q: '英文怎麼說？', answer: 'reliable', sub: '免費開源 · 沒有廣告 · 沒網路也能查' },
      say: { title: '靠譜', q: '英文怎麼說？', answer: 'reliable',
        sub: '輸入中文，馬上知道英文怎麼說、怎麼讀。', tags: ['免費開源', '沒有廣告', '沒網路也能查'] },
      voice: { title: '沒聽清', q: '剛才那個詞是什麼？', answer: 'deadline', note: '截止日期', sub: '英文即時轉成文字，點一下生詞看中文。' },
      pronounce: { title: '怎麼讀', q: '這個詞你讀對了嗎？', answer: 'comfortable', note: '/ˈkʌmfətəbl/', sub: '點喇叭聽發音，音標就在旁邊。' },
      ocr: { title: '看不懂', q: '菜單上寫的是什麼？', answer: 'beetroot', note: '甜菜根', sub: '拍菜單、路牌、說明書，點詞就查。' },
      reading: { title: '太長了', q: '客戶到底要什麼？', answer: 'invoice', note: '發票', sub: '整段貼進來，每個詞都能點開看。' },
      phrases: { title: '怎麼搭配', q: 'attention 前面用哪個動詞？', answer: 'pay attention', note: '專心', sub: '常用詞組和詞形變化，一頁看全。' },
      widgets: { title: '抬眼學', q: '每天都有新詞', answer: 'happy', note: '快樂', sub: '選好級別，鎖定畫面和主畫面上就能學。',
        play: '選好級別，主畫面上就能學，顏色隨桌布變化。' },
      home: { title: '不打擾', q: '查詞，就只是查詞', answer: '沒有廣告', note: '沒有會員', sub: '免費開源，不用註冊，沒網路也能查。' },
    },
    'en-US': {
      name: 'Shenzhen Dictionary',
      feature: { title: 'Every moment is\na Chinese lesson', sub: 'Free, open-source dictionary for Mandarin and Cantonese' },
      hero: { title: 'Every moment is\na Chinese lesson',
        sub: 'Read the signs around you, catch what people say, and take apart any sentence.',
        tags: ['Free and open source', 'No ads', 'Works offline'] },
      widgets: { title: 'A new Chinese word\nevery day',
        sub: 'Pick your level and learn new words right from your Lock Screen and Home Screen.',
        play: 'Pick your level and learn new words right from your home screen, in the colors of your wallpaper.' },
      english: { title: 'How do you say\nthat in Chinese?',
        sub: '117,000 English words and phrases, with Chinese meanings, pinyin and tones.' },
      ocr: { title: 'Read the signs\naround you',
        sub: 'Menus, street signs, packaging: point the camera or open a photo, then tap any word.' },
      voice: { title: 'Subtitles for\nreal life',
        sub: 'Live transcription on your device. New word in a meeting? Tap it to look it up.' },
      search: { title: 'Heard it, but\nnot so clearly?',
        sub: 'Type the sounds you caught, no tones needed, even just initials: “nh” finds 你好.' },
      sentence: { title: 'Understand any\nsentence',
        sub: 'Text is split into words. Tap a word, or any character inside it, to see what it means.' },
      entry: { title: 'Every word,\ntaken apart',
        sub: 'Meanings, audio and examples, plus the parts each character is built from.' },
      strokes: { title: 'Learn the strokes.\nThen draw them.',
        sub: 'Stroke-order animation and guided practice for every character.' },
      hsk: { title: 'The new HSK,\ngrammar included',
        sub: 'All 11,000 words and 593 grammar points, with lessons in plain English.' },
    },
  },
};
