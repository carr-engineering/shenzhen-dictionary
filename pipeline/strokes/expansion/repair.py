"""Search compatible donor alternatives for unresolved characters.

All coordinates come from the training library and the pre-existing draft.
Candidate generation uses Chinese stroke codes and GlyphWiki geometry only.
"""

import argparse
import json
from functools import lru_cache
from itertools import product
from pathlib import Path

from compose import Composer, dependencies, geometry_corpus
from consensus import FontCheck, chinese_donor, proof, reconstruct
from corrections import reconcile, reviewed
from crosscheck import Comparator
from engine import Plan, Unsupported
from generate import assessment, description, digest
from quality import classes, ink, reference_mask
from references import HERE, Inputs, build
from viewer import load


class Search:
    def __init__(self, engine):
        self.engine = engine
        self.inputs = engine.inputs
        self.profile = lru_cache(maxsize=None)(self.profile)

    def profile(self, p):
        lines = self.engine.corpus[p.donor]['medians']
        options = {
            ''.join(code[i] for i in p.indices)
            for code in self.inputs.refs.get(p.donor, ())
            if len(code) == len(lines)
        }
        possible = [classes(lines[i]) + reviewed().get((p.donor, i), '') for i in p.indices]
        return [code for code in sorted(options) if all(a in b for a, b in zip(code, possible))]

    def candidates(self, ch, plan):
        op, labels = self.engine.trees[ch]
        direct = labels == [p.label for p, _ in plan.parts]
        pools = []
        for i, (p, box) in enumerate(plan.parts):
            candidates = self.engine.candidates(p.label, op, i)
            valid = {}
            for a in dict.fromkeys((p, *candidates)):
                if a.donor == ch or not chinese_donor(self.inputs, a):
                    continue
                original = self.engine.outline_box(a)
                factors = [(box[k + 1] - box[k]) / (original[k + 1] - original[k]) for k in (0, 2)]
                if min(factors) < 0.3 or max(factors) > 1.9:
                    continue
                for code in self.profile(a):
                    cost = abs(factors[0] / factors[1] - 1)
                    valid.setdefault(code, []).append(((a != p, cost), a))
            if not valid:
                return
            pools.append(valid)
        codes = [
            c for c in self.inputs.refs[ch] if not self.inputs.wu.get(ch) or c in self.inputs.wu[ch]
        ]
        sizes = [sorted({len(k) for k in v}) for v in pools]
        seen = set()
        for counts in product(*sizes):
            seq = [c for c in codes if len(c) == sum(counts)]
            if not seq:
                continue
            if counts == tuple(len(p.indices) for p, _ in plan.parts):
                order = plan.order
            elif direct:
                try:
                    groups = [[(i, j) for j in range(n)] for i, n in enumerate(counts)]
                    order = dependencies(op, labels[0], groups, ch=ch, labels=labels)
                except Unsupported:
                    continue
            else:
                continue
            for code in seq:
                ranked = []
                for i, pool in enumerate(pools):
                    want = ''.join(code[j] for j, (a, b) in enumerate(order) if a == i)
                    if want not in pool:
                        break
                    ranked.append([p for _, p in sorted(pool[want], key=lambda t: t[0])[:6]])
                if len(ranked) != len(pools):
                    continue
                # Start at the best fit and move one component at a time.
                first = tuple(group[0] for group in ranked)
                for i, group in enumerate(ranked):
                    for part in group:
                        parts = first[:i] + (part,) + first[i + 1 :]
                        if parts in seen:
                            continue
                        seen.add(parts)
                        out = Plan([(a, b) for a, (_, b) in zip(parts, plan.parts)], order)
                        if out.parts != plan.parts:
                            yield out


def search(inputs, folder, release):
    ledger = load(folder / 'ledger.json.gz')
    live = load(release)['records']
    engine = Composer(inputs, geometry_corpus(inputs))
    searcher = Search(engine)
    font, second = FontCheck(inputs.ukai), FontCheck(inputs.babel)
    comparator = Comparator(inputs.babel.parent / 'chai.tgz')
    results = {}
    attempted = 0
    for ch, row in ledger.items():
        if ch in live or not row.get('parts') or row['method'] == 'recipe':
            continue
        original = reconstruct(row)
        mask = reference_mask(inputs.shapes.get(ch)[1])
        found = []
        for plan in searcher.candidates(ch, original):
            attempted += 1
            record = engine.render(plan, build.transform, inputs.codec)
            x = assessment(inputs, ch, record, mask)
            if not x['code'] or 'layout' in x['flags']:
                continue
            if x['code'] not in inputs.wu.get(ch, [x['code']]):
                continue
            x.update(description(plan), method='variant')
            reconcile(engine, plan, record, x)
            evidence = proof(engine, ch, record, x, plan, font, second, comparator)
            if not evidence or ink(record):
                continue
            score = x['mean'] + x['d95'] * 0.1
            found.append(
                (score, dict(before=row['sha256'], after=digest(record), **description(plan)))
            )
        if found:
            results[ch] = min(found, key=lambda v: v[0])[1]
        if len(results) and len(results) % 50 == 0 and found:
            print(len(results), attempted, flush=True)
    print(len(results), attempted)
    (folder / 'substitutions.json').write_text(
        json.dumps(results, ensure_ascii=False, sort_keys=True) + '\n'
    )


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--folder', type=Path, default=build.ROOT / 'pipeline/out/stroke-coverage')
    parser.add_argument('--sources', type=Path, default=build.ROOT / 'work/coverage')
    parser.add_argument('--animator', type=Path, default=build.ANIMATOR)
    parser.add_argument('--release', type=Path, default=HERE / 'released.json.gz')
    args = parser.parse_args()
    search(Inputs(args.animator, args.sources), args.folder, args.release)
