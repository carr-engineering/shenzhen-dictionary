#!/bin/sh
# Run from repository root. Extract just the comparison fonts, never install them.
set -eu
dir=${1:-work/coverage}
mkdir -p "$dir"
fetch(){
    if [ ! -s "$dir/$2" ]; then
        curl -fLsS --retry 3 "$1" -o "$dir/$2.part"
        mv "$dir/$2.part" "$dir/$2"
    fi
}
github=https://raw.githubusercontent.com
for lang in ZhHans ZhHant Ja; do
    name="graphics$lang.txt"
    fetch "$github/parsimonhi/animCJK/5bcfadee2ecdea8f87bea22fef6985017b116191/$name" "$name"
done
fetch "$github/rime/rime-stroke/f82e1d854e8bed022a743e6bbdeb798b6193ce07/stroke.dict.yaml" stroke.dict.yaml
fetch "$github/takushun-wu/han-ideographs-stroke-order/9fda75e04642ea9aec17afa0434c91b2fd6a90df/order.tsv" order.tsv
fetch "https://registry.npmjs.org/hanzi-chai/-/hanzi-chai-0.3.1.tgz" chai.tgz
fetch "https://www.babelstone.co.uk/Fonts/Download/BabelStoneHan-16.0.3.zip" han.zip
fetch "https://deb.debian.org/debian/pool/main/f/fonts-arphic-ukai/fonts-arphic-ukai_0.2.20080216.2-6_all.deb" ukai.deb
# The URLs are versioned. Verify the archives before extracting any files.
python3 - "$dir" <<'PY'
import hashlib,sys
from pathlib import Path
for name, digest in [
    ('han.zip','6a928e436ee52d1857c32b5e4d5e71f4f0a9d13ccf660fc4f1ff08df930e12dc'),
    ('ukai.deb','3e716a67bc211db86c47f6b54feeaab44c7eed8912d0a8d1b59f3a1051dd395c')]:
    if hashlib.sha256((Path(sys.argv[1])/name).read_bytes()).hexdigest()!=digest:
        raise SystemExit('Unexpected reference archive '+name)
PY
unzip -p "$dir/han.zip" '*.ttf' > "$dir/BabelStoneHan.ttf"
font=usr/share/fonts/truetype/arphic/ukai.ttc
mkdir -p "$dir/$(dirname "$font")"
ar -p "$dir/ukai.deb" data.tar.xz | tar -xOJf - "./$font" > "$dir/$font"
test -s "$dir/$font"
