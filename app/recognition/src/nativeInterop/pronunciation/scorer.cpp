// The scorer in native code: sound in, scores per syllable out. The same arithmetic as szpron/feats.py, model.py,
// align.py and score.py (and web/engine.js, which it was written from). android/check.sh compares it with the original.

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

namespace {
constexpr int HOP = 160, WIN = 400, NFFT = 512, MELS = 80, DIM = 83, PWIN = 640, PFFT = 2048, LAG0 = 32, LAG1 = 266, SIL = 60;
constexpr int INI = 21, FIN = 40, TONES = 5, LAGS = LAG1 - LAG0 + 1;
using Vec = std::vector<double>;
using Flt = std::vector<float>;

// ---------- Fourier transform ----------
struct Fft {
    int n;
    Vec cs, sn, re, im;                       // the turns of each round, one round after the other
    std::vector<int> rev;
    explicit Fft(int size) : n(size), re(size), im(size), rev(size) {
        for (int half = 1; half < n; half *= 2)
            for (int k = 0; k < half; k++) { cs.push_back(std::cos(M_PI * k / half)); sn.push_back(std::sin(M_PI * k / half)); }
        int bits = 0;
        while (1 << bits < n) bits++;
        for (int i = 0; i < n; i++) { int r = 0; for (int b = 0; b < bits; b++) r |= ((i >> b) & 1) << (bits - 1 - b); rev[i] = r; }
    }
    void run() {
        const double *c = cs.data(), *s = sn.data();
        for (int half = 1; half < n; c += half, s += half, half *= 2)
            for (int i = 0; i < n; i += 2 * half) {
                double *__restrict r0 = &re[i], *__restrict r1 = &re[i + half], *__restrict i0 = &im[i], *__restrict i1 = &im[i + half];
                for (int k = 0; k < half; k++) {
                    double a = r1[k] * c[k] + i1[k] * s[k], b = i1[k] * c[k] - r1[k] * s[k];
                    r1[k] = r0[k] - a; i1[k] = i0[k] - b; r0[k] += a; i0[k] += b;
                }
            }
    }
    template <class F> void power(int len, F get) {
        std::fill(re.begin(), re.end(), 0); std::fill(im.begin(), im.end(), 0);
        for (int i = 0; i < len; i++) re[rev[i]] = get(i);
        run();
    }
    void correlate(double *out, int count, Vec &p) {       // autocorrelation of what power() left here
        p.resize(n);
        for (int i = 0; i < n; i++) p[i] = re[i] * re[i] + im[i] * im[i];
        std::fill(im.begin(), im.end(), 0);
        for (int i = 0; i < n; i++) re[rev[i]] = p[i];
        run();
        for (int i = 0; i < count; i++) out[i] = re[i] / n;
    }
};
Vec hann(int n) { Vec w(n); for (int i = 0; i < n; i++) w[i] = 0.5 - 0.5 * std::cos(2 * M_PI * i / n); return w; }

struct Tables {
    Vec a = hann(WIN), b = hann(PWIN), shape;
    std::vector<std::vector<std::pair<int, double>>> bank{MELS};
    Tables() : shape(LAG1 + 2) {
        Fft f(PFFT); Vec p;
        f.power(PWIN, [&](int i) { return b[i]; });
        f.correlate(shape.data(), LAG1 + 2, p);
        double top = shape[0];
        for (double &v : shape) v /= top;
        auto mel = [](double q) { return 2595 * std::log10(1 + q / 700); };
        double lo = mel(20), hi = mel(7600), edge[MELS + 2];
        for (int i = 0; i < MELS + 2; i++) edge[i] = 700 * (std::pow(10, (lo + (hi - lo) * i / (MELS + 1)) / 2595) - 1);
        for (int m = 0; m < MELS; m++) for (int k = 0; k <= NFFT / 2; k++) {
            double q = k * 16000.0 / NFFT, v = std::min((q - edge[m]) / (edge[m + 1] - edge[m]), (edge[m + 2] - q) / (edge[m + 2] - edge[m + 1]));
            if (v > 0) bank[m].push_back({k, v});
        }
    }
};
const Tables &tables() { static const Tables t; return t; }

// ---------- pitch ----------
Vec track(const Vec &acf, int T) {
    constexpr int K = 6;
    Vec cand(T * K), str(T * K, -1e9), score(K), next(K), lag(T);
    std::vector<uint8_t> back(T * K);
    for (int t = 0; t < T; t++) {
        str[t * K] = 0;
        int m = 1;
        for (int k = 1; k < LAGS - 1; k++) {
            double a = acf[t * LAGS + k - 1], b = acf[t * LAGS + k], c = acf[t * LAGS + k + 1];
            if (!(b > 0.25 && b >= a && b > c)) continue;
            double q = a - 2 * b + c, d = q != 0 ? 0.5 * (a - c) / q : 0, s = b - 0.029 * std::log(double(LAG0 + k) / LAG0) - 0.45;
            int j = 1;
            if (m < K) j = m++;
            else { for (int z = 2; z < K; z++) if (str[t * K + z] < str[t * K + j]) j = z; if (str[t * K + j] >= s) continue; }
            cand[t * K + j] = LAG0 + k + d; str[t * K + j] = s;
        }
    }
    std::copy_n(str.begin(), K, score.begin());
    for (int t = 1; t < T; t++) {
        for (int j = 0; j < K; j++) {
            double best = -1e18, b = cand[t * K + j]; int arg = 0;
            for (int i = 0; i < K; i++) {
                double a = cand[(t - 1) * K + i], c = a == 0 && b == 0 ? 0 : a == 0 || b == 0 ? 0.18 : 1.2 * 1.4427 * std::fabs(std::log(a / b));
                if (score[i] - c > best) { best = score[i] - c; arg = i; }
            }
            next[j] = best + str[t * K + j]; back[t * K + j] = uint8_t(arg);
        }
        std::swap(score, next);
    }
    int j = int(std::max_element(score.begin(), score.end()) - score.begin());
    for (int t = T - 1; t >= 0; t--) { lag[t] = cand[t * K + j]; j = back[t * K + j]; }
    return lag;
}
Vec smooth(const Vec &v, int k) {
    int h = k / 2, n = int(v.size()); Vec out(n);
    for (int i = 0; i < n; i++) { double s = 0; for (int d = -h; d <= h; d++) s += v[std::clamp(i + d, 0, n - 1)]; out[i] = s / k; }
    return out;
}

struct Heard { int T = 0; std::vector<uint8_t> u8; Vec hz; };

/** Samples at 16 kHz -> what the network sees (83 numbers every 10 ms), and the pitch. */
Heard features(const float *x, int len) {
    const Tables &tb = tables();
    int T = (len + HOP - 1) / HOP, W = LAG1 + 2;
    Vec mel(size_t(T) * MELS), mean(T), acf(size_t(T) * W);
    auto at = [&](int i) { return i >= 0 && i < len ? double(x[i]) : 0.0; };
    auto some = [&](int from, int to) {
        Fft fa(NFFT), fb(PFFT); Vec p;
        for (int t = from; t < to; t++) {
            int a = t * HOP - WIN / 2, b = t * HOP - PWIN / 2;
            fa.power(WIN, [&](int i) { return at(a + i) * tb.a[i]; });
            for (int m = 0; m < MELS; m++) {
                double s = 0;
                for (auto [k, w] : tb.bank[m]) s += w * (fa.re[k] * fa.re[k] + fa.im[k] * fa.im[k]);
                mel[size_t(t) * MELS + m] = s; mean[t] += s / MELS;
            }
            double dc = 0;
            for (int i = 0; i < PWIN; i++) dc += at(b + i) / PWIN;
            fb.power(PWIN, [&](int i) { return (at(b + i) - dc) * tb.b[i]; });
            fb.correlate(&acf[size_t(t) * W], W, p);
        }
    };
    constexpr int HANDS = 3;
    std::vector<std::thread> hands;
    for (int h = 1; h < HANDS; h++) hands.emplace_back(some, T * h / HANDS, T * (h + 1) / HANDS);
    some(0, T / HANDS);
    for (auto &h : hands) h.join();

    Vec sorted = mean; std::sort(sorted.begin(), sorted.end());
    double q = 0.95 * (T - 1); int f = int(q);
    double loud = sorted[f] + (q - f) * (sorted[std::min(T - 1, f + 1)] - sorted[f]) + 1e-10, top = 1e-6;
    for (int t = 0; t < T; t++) top = std::max(top, acf[size_t(t) * W]);
    Vec seg(size_t(T) * LAGS), strength(T);
    for (int t = 0; t < T; t++) {
        double e = acf[size_t(t) * W] + 1e-4 * top;
        for (int k = 0; k < LAGS; k++) { double v = acf[size_t(t) * W + LAG0 + k] / e / tb.shape[LAG0 + k]; seg[size_t(t) * LAGS + k] = v; strength[t] = std::max(strength[t], v); }
    }
    Heard out; out.T = T; out.hz = track(seg, T);
    std::vector<int> voiced;
    for (int t = 0; t < T; t++) { double &l = out.hz[t]; l = l > 0 ? 16000 / std::max(l, 1.0) : 0; if (l > 0) voiced.push_back(t); }
    Vec logf(T), slope(T);
    if (!voiced.empty()) {
        size_t n = 0;
        for (int t = 0; t < T; t++) {
            while (n + 1 < voiced.size() && voiced[n + 1] <= t) n++;
            int a = voiced[n], b = voiced[std::min(n + 1, voiced.size() - 1)];
            double va = std::log2(out.hz[a]), vb = std::log2(out.hz[b]);
            logf[t] = t <= a || a == b ? va : va + (vb - va) * (t - a) / (b - a);
        }
        logf = smooth(logf, 3);
        for (int i = 0; i < T; i++) slope[i] = T < 2 ? 0 : i == 0 ? logf[1] - logf[0] : i == T - 1 ? logf[i] - logf[i - 1] : (logf[i + 1] - logf[i - 1]) / 2;
        slope = smooth(slope, 5);
        for (double &v : slope) v *= 100.0 / 8;
        for (double &v : logf) v -= std::log2(180.0);
    }
    out.u8.resize(size_t(T) * DIM);
    auto put = [&](int t, int i, double v) { out.u8[size_t(t) * DIM + i] = uint8_t(std::floor((std::clamp(v, -3.0, 3.0) + 3) * (255.0 / 6) + 0.5)); };
    for (int t = 0; t < T; t++) {
        for (int m = 0; m < MELS; m++) put(t, m, std::log(mel[size_t(t) * MELS + m] / loud + 3e-5) / 4);
        put(t, 80, logf[t] * 1.5); put(t, 81, slope[t]); put(t, 82, (out.hz[t] > 0 ? std::clamp(strength[t], 0.0, 1.0) : 0) * 2 - 1);
    }
    return out;
}

// ---------- network ----------
struct Layer { int o, i, k, step; Flt w, bias; };          // step: how far apart the k frames are
struct Net { std::vector<Layer> layers; int ear, blocks, tones, judges; Flt prior; };
struct Out { int T, P; Flt phones, tones, verdicts; };

/** y = x * w for T frames, four frames at a time. */
Flt point(const Flt &x, int T, const Layer &l, bool relu) {
    int n = l.i, o = l.o; Flt y(size_t(T) * o);
    for (int t = 0; t < T; t += 4) {
        int m = std::min(4, T - t);
        const float *a = &x[size_t(t) * n], *b = m > 1 ? a + n : a, *c = m > 2 ? a + 2 * n : a, *d = m > 3 ? a + 3 * n : a;
        for (int q = 0; q < o; q++) {
            const float *w = &l.w[size_t(q) * n]; float s[4] = {0, 0, 0, 0}, s0 = 0, s1 = 0, s2 = 0, s3 = 0;
            for (int i = 0; i < n; i++) { s0 += w[i] * a[i]; s1 += w[i] * b[i]; s2 += w[i] * c[i]; s3 += w[i] * d[i]; }
            s[0] = s0; s[1] = s1; s[2] = s2; s[3] = s3;
            for (int j = 0; j < m; j++) { float v = s[j] + l.bias[q]; y[size_t(t + j) * o + q] = relu && v < 0 ? 0 : v; }
        }
    }
    return y;
}
/** Each channel on its own over k frames that lie `step` apart. Weights are stored frame by frame. */
Flt depth(const Flt &x, int T, const Layer &l) {
    int o = l.o, h = l.k / 2; Flt y(size_t(T) * o);
    for (int t = 0; t < T; t++) {
        float *__restrict z = &y[size_t(t) * o];
        std::copy(l.bias.begin(), l.bias.end(), z);
        for (int j = 0, at = t - h * l.step; j < l.k && at < T; j++, at += l.step) {
            if (at < 0) continue;
            const float *w = &l.w[size_t(j) * o], *q = &x[size_t(at) * o];
            for (int c = 0; c < o; c++) z[c] += w[c] * q[c];
        }
    }
    return y;
}
Flt chain(const Net &net, Flt h, int T, size_t from, int count) {
    for (int b = 0; b < count; b++) {
        const Layer *l = &net.layers[from + b * 3];
        Flt y = point(point(depth(h, T, l[0]), T, l[1], true), T, l[2], false);
        for (size_t i = 0; i < h.size(); i++) h[i] += y[i];
    }
    return h;
}
/** A convolution over every second frame (or every one): n frames of i numbers in, T frames of o numbers out. Weights are stored as frame, input, output. */
Flt halved(const Flt &x, int n, int T, const Layer &l, int step = 2) {
    int d = l.o, m = l.i; Flt y(size_t(T) * d);
    for (int t = 0; t < T; t++) {
        float *__restrict r = &y[size_t(t) * d];
        std::copy(l.bias.begin(), l.bias.end(), r);
        for (int j = 0; j < l.k; j++) {
            int q = step * t + j - l.k / 2;
            if (q < 0 || q >= n) continue;
            for (int i = 0; i < m; i++) { float v = x[size_t(q) * m + i]; const float *w = &l.w[(size_t(j) * m + i) * d]; for (int c = 0; c < d; c++) r[c] += w[c] * v; }
        }
    }
    return y;
}

// ---------- Whisper's ear (szpron/ear.py) ----------
constexpr int HEADS = 6;
constexpr int earLayers(int n) { return n ? 6 + 8 * n : 0; }      // how many of the layers belong to it
/** GELU from a table, 256 steps for each unit, straight lines in between. */
void gelu(Flt &y) {
    static const Flt bend = [] { Flt b(8 * 256 + 2); for (size_t i = 0; i < b.size(); i++) { double x = i / 256.0 - 4; b[i] = float(x * (1 + std::erf(x / std::sqrt(2.0))) / 2); } return b; }();
    for (float &v : y) {
        if (v <= -4) v = 0;
        else if (v < 4) { float p = (v + 4) * 256; int a = int(p); v = bend[a] + (bend[a + 1] - bend[a]) * (p - float(a)); }
    }
}
Flt level(const Flt &x, int T, const Layer &l) {
    int o = l.o; Flt y(size_t(T) * o);
    for (int t = 0; t < T; t++) {
        const float *q = &x[size_t(t) * o]; float *__restrict z = &y[size_t(t) * o]; float m = 0, v = 0;
        for (int c = 0; c < o; c++) m += q[c];
        m /= float(o);
        for (int c = 0; c < o; c++) v += (q[c] - m) * (q[c] - m);
        v = 1 / std::sqrt(v / float(o) + 1e-5f);
        for (int c = 0; c < o; c++) z[c] = (q[c] - m) * v * l.w[c] + l.bias[c];
    }
    return y;
}
/** Every frame takes what it needs from all the others. */
Flt attend(const Flt &q, const Flt &k, const Flt &v, int T, int d) {
    int s = d / HEADS; float f = 1 / std::sqrt(float(s)); Flt y(size_t(T) * d), a(T);
    for (int g = 0; g < d; g += s) for (int t = 0; t < T; t++) {
        const float *p = &q[size_t(t) * d + g]; float *__restrict z = &y[size_t(t) * d + g]; float top = -1e9f, sum = 0;
        for (int u = 0; u < T; u++) { const float *r = &k[size_t(u) * d + g]; float e = 0; for (int c = 0; c < s; c++) e += p[c] * r[c]; a[u] = e * f; top = std::max(top, a[u]); }
        for (int u = 0; u < T; u++) { a[u] = std::exp(a[u] - top); sum += a[u]; }
        for (int u = 0; u < T; u++) { float e = a[u] / sum; if (e < 1e-9f) continue; const float *r = &v[size_t(u) * d + g]; for (int c = 0; c < s; c++) z[c] += e * r[c]; }
    }
    return y;
}
Flt ear(const Net &net, const Flt &x, int n, int T) {
    const Layer *l = net.layers.data(); int d = l[2].o; Flt loud(size_t(n) * MELS), tune(size_t(n) * 3);
    for (int t = 0; t < n; t++) {
        for (int m = 0; m < MELS; m++) loud[size_t(t) * MELS + m] = std::exp(4 * x[size_t(t) * DIM + m]);
        for (int m = 0; m < 3; m++) tune[size_t(t) * 3 + m] = x[size_t(t) * DIM + MELS + m];
    }
    Flt h = point(loud, n, l[0], false);
    for (float &v : h) v = (std::log10(std::max(v, 0.0f) + 1e-8f) + 4) / 4;
    h = halved(h, n, n, l[1], 1); gelu(h);
    h = halved(h, n, T, l[2]); gelu(h);
    auto add = [&](const Flt &y) { for (size_t i = 0; i < h.size(); i++) h[i] += y[i]; };
    add(halved(tune, n, T, l[3]));
    for (int i = 0, half = d / 2; i < half; i++) {
        double turn = std::exp(-std::log(10000.0) / (half - 1) * i);
        for (int t = 0; t < T; t++) { h[size_t(t) * d + i] += float(std::sin(t * turn)); h[size_t(t) * d + half + i] += float(std::cos(t * turn)); }
    }
    l += 4;
    for (int b = 0; b < net.ear; b++, l += 8) {                // levelled, asking, offering, giving, out; levelled, up, down
        Flt y = level(h, T, l[0]);
        add(point(attend(point(y, T, l[1], false), point(y, T, l[2], false), point(y, T, l[3], false), T, d), T, l[4], false));
        y = point(level(h, T, l[5]), T, l[6], false); gelu(y);
        add(point(y, T, l[7], false));
    }
    return point(level(h, T, l[0]), T, l[1], false);
}
Out run(const Net &net, const Heard &f) {
    int n = f.T + SIL, T = (n + 1) / 2;
    Flt x(size_t(n) * DIM);
    for (size_t i = 0; i < f.u8.size(); i++) x[i] = f.u8[i] * (6.0f / 255) - 3;
    for (int t = f.T; t < n; t++) { std::fill_n(&x[size_t(t) * DIM], MELS, -2.6f); x[size_t(t) * DIM + 82] = -1; }
    size_t from = net.ear ? size_t(earLayers(net.ear)) : 1; Flt h;
    if (net.ear) h = ear(net, x, n, T);
    else { h = halved(x, n, T, net.layers[0]); for (float &v : h) v = v > 0 ? v : 0; }
    h = chain(net, std::move(h), T, from, net.blocks);
    size_t at = from + 3 * size_t(net.blocks + net.tones); int keep = (f.T + 1) / 2;
    Out out{keep, net.layers[at].o, {}, {}, {}};
    out.phones = point(h, keep, net.layers[at], false);
    out.tones = point(chain(net, h, T, from + 3 * size_t(net.blocks), net.tones), keep, net.layers[at + 1], false);
    out.verdicts = net.judges ? point(chain(net, h, T, at + 2, net.judges), keep, net.layers.back(), false) : out.phones;
    return out;
}

// ---------- lining sounds up with the audio ----------
void logsoft(double *v, int n) {
    double m = *std::max_element(v, v + n), s = 0;
    for (int i = 0; i < n; i++) s += std::exp(v[i] - m);
    for (int i = 0; i < n; i++) v[i] -= m + std::log(s);
}
struct Span { int a, b; };

using Text = std::vector<std::vector<int>>;                  // the sounds of every syllable
/** The text as steps to go through: its sounds, with a gap (0) between all of them. */
struct Steps {
    std::vector<int> state{0}, owner{-1}, gap{0}; std::vector<char> optional{1}; int total = 0;   // gap: the step before every syllable, and the last one
    explicit Steps(const Text &syllables) {
        for (auto &syl : syllables) {
            for (size_t j = 0; j < syl.size(); j++) {
                if (state.size() > 1 && j) push(0, -1, true);
                if (state.size() > 2 && state[state.size() - 2] == syl[j]) optional.back() = 0;
                push(syl[j], total++, false);
            }
            push(0, -1, true); gap.push_back(int(state.size()) - 1);
        }
    }
    void push(int p, int own, bool skip) { state.push_back(p); owner.push_back(own); optional.push_back(skip); }
};
Vec chances(const Net &net, const Out &o) {
    int T = o.T, P = o.P; Vec em(size_t(T) * P);
    for (int t = 0; t < T; t++) {
        double *r = &em[size_t(t) * P];
        for (int p = 0; p < P; p++) r[p] = o.phones[size_t(t) * P + p];
        logsoft(r, P);
        for (int p = 0; p < P; p++) r[p] -= 0.3 * net.prior[p];
    }
    return em;
}

/** How well the recording fits this text: the best way through it, as in align(). */
double fit(const Vec &em, int T, int P, const Text &syllables) {
    Steps x(syllables); int S = int(x.state.size()); constexpr double NO = -1e18;
    if (T < x.total + 1) return NO;
    Vec v(S, NO); v[0] = em[0]; if (S > 1) v[1] = em[x.state[1]];
    for (int t = 1; t < T; t++) {
        const double *e = &em[size_t(t) * P];
        for (int s = S - 1; s >= 0; s--) {
            double best = v[s];
            if (s >= 1) best = std::max(best, v[s - 1]);
            if (s >= 2 && x.optional[s - 1]) best = std::max(best, v[s - 2]);
            v[s] = best + e[x.state[s]];
        }
    }
    return S > 1 ? std::max(v[S - 1], v[S - 2]) : v[0];
}

/** The price of leaving out a syllable, and each one right after it. Chosen on the development learners (android/missing.sh). */
struct Price { double first, next; };
constexpr Price LEFT_OUT{9, 0};
/** One network's guess at the syllables that were not said: the best way through the text when any of them may be jumped over. */
std::vector<char> suggest(const Vec &em, int T, int P, const Text &syllables, Price price) {
    Steps x(syllables); int S = int(x.state.size()), n = int(syllables.size()); constexpr double NO = -1e18;
    Vec v(S, NO), w(S); std::vector<int> back(size_t(T) * S), jump(size_t(T) * (n + 1), -1);      // jump: from which gap we came within the same frame
    for (int t = 0; t < T; t++) {
        for (int s = 0; s < S; s++) {
            double best = t ? v[s] : s < 2 ? 0 : NO; int arg = 0;
            if (t && s >= 1 && v[s - 1] > best) { best = v[s - 1]; arg = 1; }
            if (t && s >= 2 && x.optional[s - 1] && v[s - 2] > best) { best = v[s - 2]; arg = 2; }
            w[s] = best + em[size_t(t) * P + x.state[s]]; back[size_t(t) * S + s] = arg;
        }
        std::swap(v, w);
        double run = NO; int from = 0;
        for (int i = 0; i < n; i++) {                          // from the gap before syllable i to the one after it
            double open = v[x.gap[i]] - price.first;
            if (jump[size_t(t) * (n + 1) + i] < 0 && open > run - price.next) { run = open; from = i; } else run -= price.next;
            if (run > v[x.gap[i + 1]]) { v[x.gap[i + 1]] = run; jump[size_t(t) * (n + 1) + i + 1] = from; }
        }
    }
    std::vector<char> out(n, 1); std::vector<int> gap(S, -1);
    for (int i = 0; i <= n; i++) gap[x.gap[i]] = i;
    int s = S > 1 && v[S - 2] > v[S - 1] ? S - 2 : S - 1;
    for (int t = T - 1; t >= 0; t--) {
        if (int g = gap[s]; g > 0 && jump[size_t(t) * (n + 1) + g] >= 0) { int f = jump[size_t(t) * (n + 1) + g]; std::fill(out.begin() + f, out.begin() + g, 0); s = x.gap[f]; }
        s -= back[size_t(t) * S + s];
    }
    return out;
}

/** Which syllables were said at all? Every network suggests which ones to leave out, and the text that fits best
    for all of them together wins. Leaving out has a price, so a badly said syllable still counts as said. */
std::vector<char> said(const std::vector<Vec> &ems, const std::vector<int> &Ts, int P, const Text &text, Price price) {
    int n = int(text.size()); using Mask = std::vector<char>;
    auto worth = [&](const Mask &m) {
        Text left; double cost = 0;
        for (int i = 0; i < n; i++) if (m[i]) left.push_back(text[i]); else cost += i && !m[i - 1] ? price.next : price.first;
        double sum = 0;
        for (size_t k = 0; k < ems.size(); k++) sum += fit(ems[k], Ts[k], P, left);
        return sum / double(ems.size()) - cost;
    };
    Mask best(n, 1); double top = worth(best);
    auto consider = [&](const Mask &m) { double w = worth(m); if (w > top + 1e-6) { top = w; best = m; return true; } return false; };
    for (size_t k = 0; k < ems.size(); k++) consider(suggest(ems[k], Ts[k], P, text, price));
    for (bool better = true; better;) {
        better = false;
        for (int i = 0; i < n; i++) { Mask m = best; m[i] = !m[i]; better |= consider(m); }
    }
    return best;
}

/** One stretch of frames for every sound, in order; empty if the recording is too short. */
std::vector<Span> align(const Vec &em, int T, int P, const Text &syllables) {
    Steps x(syllables); auto &state = x.state, &owner = x.owner; auto &optional = x.optional; int total = x.total;
    if (T < total + 1) return {};
    int S = int(state.size()); std::vector<uint8_t> back(size_t(T) * S); Vec score(S, -1e18), next(S);
    score[0] = em[state[0]]; if (S > 1) score[1] = em[state[1]];
    for (int t = 1; t < T; t++) {
        for (int s = 0; s < S; s++) {
            double best = score[s]; int arg = 0;
            if (s >= 1 && score[s - 1] > best) { best = score[s - 1]; arg = 1; }
            if (s >= 2 && optional[s - 1] && score[s - 2] > best) { best = score[s - 2]; arg = 2; }
            next[s] = best > -1e18 ? best + em[size_t(t) * P + state[s]] : -1e18;
            back[size_t(t) * S + s] = uint8_t(best > -1e18 ? arg : 0);
        }
        std::swap(score, next);
    }
    int s = S > 1 && score[S - 2] > score[S - 1] ? S - 2 : S - 1;
    if (score[s] < -1e17) return {};
    std::vector<Span> spans(total, Span{-1, -1});
    for (int t = T - 1; t >= 0; t--) {
        if (owner[s] >= 0) { Span &c = spans[owner[s]]; if (c.a < 0) c = {t, t + 1}; else c.a = t; }
        s -= back[size_t(t) * S + s];
    }
    return spans;
}
std::vector<Span> widen(const std::vector<Span> &v, int by, int frames) {
    std::vector<Span> out(v.size());
    for (size_t n = 0; n < v.size(); n++) out[n] = {std::max(n ? v[n - 1].b : 0, v[n].a - by), std::min(n + 1 < v.size() ? v[n + 1].a : frames, v[n].b + by)};
    return out;
}
/** Average of m over [a, b), for `count` neighbouring columns, as log chances, added to `sum`. */
void opinion(const Flt &m, int width, Span at, int first, int count, double *sum) {
    double v[FIN];
    for (int i = 0; i < count; i++) { double s = 0; for (int t = at.a; t < at.b; t++) s += m[size_t(t) * width + first + i]; v[i] = s / (at.b - at.a); }
    logsoft(v, count);
    for (int i = 0; i < count; i++) sum[i] += v[i];
}

std::vector<std::unique_ptr<Net>> nets;
std::mutex guard;

void add(const uint8_t *bytes, const std::vector<int> &shapes, int ear, int blocks, int tones, int judges, Flt prior) {
    auto net = std::make_unique<Net>(); size_t total = 0;
    for (size_t s = 0; s < shapes.size(); s += 4) total += 2 * size_t(shapes[s]);
    const auto *by = reinterpret_cast<const int8_t *>(bytes + total * 4); size_t f = 0;
    for (size_t s = 0; s < shapes.size(); s += 4) {
        Layer l{shapes[s], shapes[s + 1], shapes[s + 2], shapes[s + 3], {}, {}}; Flt scale(l.o); l.bias.resize(l.o);
        std::memcpy(scale.data(), bytes + f * 4, size_t(l.o) * 4); std::memcpy(l.bias.data(), bytes + (f + l.o) * 4, size_t(l.o) * 4);
        l.w.resize(size_t(l.o) * l.i * l.k);
        for (int c = 0; c < l.o; c++) for (int i = 0; i < l.i; i++) for (int k = 0; k < l.k; k++)
            l.w[l.k == 1 ? size_t(c) * l.i + i : (size_t(k) * l.i + i) * l.o + c] = by[(size_t(c) * l.i + i) * l.k + k] * scale[c];
        f += 2 * size_t(l.o); by += size_t(l.o) * l.i * l.k;
        net->layers.push_back(std::move(l));
    }
    net->ear = ear; net->blocks = blocks; net->tones = tones; net->judges = judges; net->prior = std::move(prior);
    nets.push_back(std::move(net));
}

/** Returns T, the pitch of every 10 ms, then for each syllable: start, end, start and end of the tone (all in 20 ms),
    and the log chances of the 21 consonants, 40 vowels and 5 tones. The start is -1 if the syllable was not said. */
Flt score(const float *x, int len, const Text &text, int wideTone, int wideSound) {
    if (nets.empty() || len < HOP * 4) return {};
    Heard f = features(x, len);
    std::vector<Out> outs(nets.size()); std::vector<Vec> ems(nets.size()); std::vector<int> Ts(nets.size()); std::vector<std::thread> hands;
    auto listen = [&](size_t n) { outs[n] = run(*nets[n], f); ems[n] = chances(*nets[n], outs[n]); Ts[n] = outs[n].T; };
    for (size_t n = 1; n < nets.size(); n++) hands.emplace_back(listen, n);
    listen(0);
    for (auto &h : hands) h.join();
    auto there = said(ems, Ts, outs[0].P, text, LEFT_OUT);      // what was not said is left out, so that it gets no score and spoils no other
    Text syllables; std::vector<size_t> place; std::vector<char> consonant;
    for (size_t i = 0; i < text.size(); i++) if (there[i]) { syllables.push_back(text[i]); place.push_back(i); consonant.push_back(text[i][0] <= INI); }
    std::vector<std::vector<Span>> own(nets.size());
    for (size_t n = 0; n < nets.size(); n++) { own[n] = align(ems[n], Ts[n], outs[n].P, syllables); if (own[n].empty() && !syllables.empty()) return {}; }
    size_t S = syllables.size(), row = 4 + INI + FIN + TONES; Vec sum(S * row); Flt out(1 + f.T + text.size() * row);
    for (size_t i = 0; i < text.size(); i++) out[1 + f.T + i * row] = -1;
    out[0] = float(f.T); std::copy(f.hz.begin(), f.hz.end(), out.begin() + 1);
    for (size_t n = 0; n < nets.size(); n++) {
        auto a = widen(own[n], wideSound, outs[n].T), b = widen(own[n], wideTone, outs[n].T); size_t at = 0;
        for (size_t i = 0; i < S; i++) {
            size_t v = at + (consonant[i] ? 1 : 0), last = at + syllables[i].size() - 1; double *r = &sum[i * row];
            if (!n) { r[0] = own[0][at].a; r[1] = own[0][last].b; r[2] = b[v].a; r[3] = b[last].b; }
            if (consonant[i]) opinion(outs[n].verdicts, outs[n].P, a[at], 1, INI, r + 4);
            opinion(outs[n].verdicts, outs[n].P, a[v], 1 + INI, FIN, r + 4 + INI);
            opinion(outs[n].tones, 6, {b[v].a, b[last].b}, 1, TONES, r + 4 + INI + FIN);
            at = last + 1;
        }
    }
    for (size_t i = 0; i < S; i++) {
        double *r = &sum[i * row];
        for (size_t q = 4; q < row; q++) r[q] /= double(nets.size());
        logsoft(r + 4, INI); logsoft(r + 4 + INI, FIN); logsoft(r + 4 + INI + FIN, TONES);
        for (size_t q = 0; q < row; q++) out[1 + f.T + place[i] * row + q] = float(r[q]);
    }
    return out;
}
}  // namespace

extern "C" void pronunciation_add(const uint8_t *bytes, const int32_t *shapes, int32_t shape_count, int32_t ear, int32_t blocks, int32_t tones, int32_t judges, const float *prior, int32_t prior_count) {
    std::lock_guard<std::mutex> hold(guard);
    add(bytes, std::vector<int>(shapes, shapes + shape_count), ear, blocks, tones, judges, Flt(prior, prior + prior_count));
}

extern "C" void pronunciation_clear(void) {
    std::lock_guard<std::mutex> hold(guard);
    nets.clear();
}

extern "C" float *pronunciation_score(const float *audio, int32_t length, const int32_t *sounds, const int32_t *counts, int32_t syllables, int32_t wide_tone, int32_t wide_sound, int32_t *out_count) {
    std::lock_guard<std::mutex> hold(guard);
    Text text(static_cast<size_t>(syllables));
    for (int32_t i = 0, at = 0; i < syllables; at += counts[i++]) text[size_t(i)].assign(sounds + at, sounds + at + counts[i]);
    Flt r = score(audio, length, text, wide_tone, wide_sound);
    *out_count = int32_t(r.size());
    if (r.empty()) return nullptr;
    auto *out = static_cast<float *>(std::malloc(r.size() * sizeof(float)));
    if (out) std::copy(r.begin(), r.end(), out);
    return out;
}

extern "C" void pronunciation_free(float *result) { std::free(result); }
