"""Validate post-TextFlow fitting policy against existing full native captures.

Captured RANSAC coefficients isolate the wrapper policy from the already checked
consensus fitter. Rectangle construction, piecewise segmentation, segment fitting
and overlap rejection are recomputed. No app code or ML Kit dependency is used.
"""
import argparse
from collections import defaultdict
import json
from pathlib import Path

import numpy as np

from audit_grouping_membership import capture_key
from area_order import area_order
from check_fit_traces import rectangle, ransac
from check_piecewise_memberships import piecewise, segment_fit
from check_postfit_traces import suppress
from check_textflow_traces import normalize_orientation, overlap_components, cluster_features, build_graph, solve_graph

F = np.float32


def boxes_key(boxes):
    return tuple(sorted(tuple(float(F(v)) for v in b) for b in boxes))


def integer_key(items):
    return tuple(tuple(i['box'][:4]) for i in items)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--grouping', type=Path, required=True)
    ap.add_argument('--textflow', type=Path, required=True)
    ap.add_argument('--ransac', type=Path, help='Captured coefficients, required unless --recompute-ransac is used')
    ap.add_argument('--postfit', type=Path, required=True)
    ap.add_argument('--out', type=Path, required=True)
    ap.add_argument('--recompute-ransac', action='store_true', help='Use the reconstructed fitter instead of captured coefficients')
    ap.add_argument('--recompute-textflow', action='store_true', help='Use reconstructed proposal grouping, including member order')
    ap.add_argument('--stable-area-sort', action='store_true', help='Replace native captured area-sort order with a stable descending sort')
    ap.add_argument('--recompute-area-sort', action='store_true', help='Reconstruct the native libc++ descending-area tie order')
    args = ap.parse_args()
    if not args.recompute_ransac and args.ransac is None:
        ap.error('--ransac is required unless --recompute-ransac is used')
    if args.stable_area_sort and args.recompute_area_sort:
        ap.error('Choose only one area-sort implementation')
    initial = {}
    for path in args.textflow.glob('textflow-*.json'):
        if path.name.startswith('textflow-out-'):
            continue
        raw = json.loads(path.read_text())
        groups = json.loads(path.with_name(path.name.replace('textflow-', 'textflow-out-')).read_text())['groups']
        assert capture_key(raw) not in initial
        initial[capture_key(raw)] = groups
    consensus = {}
    for path in ([] if args.recompute_ransac else args.ransac.glob('fit-*.json')):
        if path.name.startswith('fit-out-'):
            continue
        raw = json.loads(path.read_text())
        output = json.loads(path.with_name(path.name.replace('fit-', 'fit-out-')).read_text())
        consensus[(raw['tag'], boxes_key(raw['boxes']))] = output
    postfit = defaultdict(list)
    for path in args.postfit.glob('postfit-*.json'):
        if path.name.startswith('postfit-out-'):
            continue
        raw = json.loads(path.read_text())
        order = json.loads(path.with_name(path.name.replace('postfit-', 'postfit-out-')).read_text())['order']
        postfit[(raw['tag'], integer_key(raw['items']))].append((raw, order))
    rows = []
    for path in sorted(args.grouping.glob('group-*.json')):
        raw = json.loads(path.read_text())
        expected = json.loads(path.with_name(path.name.replace('group-', 'kept-')).read_text())
        minimum = raw['config_words_offset_0x70'][(0x13c-0x70)//4]
        groups = initial[capture_key(raw)]
        ordered_groups_matched = True
        if args.recompute_textflow:
            normalized = normalize_orientation(raw)
            components = overlap_components(normalized['boxes']) if normalized['boxes'] else []
            computed = solve_graph(build_graph(normalized, components)) if components else []
            ordered_groups_matched = computed == groups
            groups = computed
        output = []
        memberships = []
        features = None
        split_calls = 0

        def append(box, group):
            output.append(dict(box=box, score=0, curved=0, height_var=0))
            memberships.append(group)

        def rectangle_row(members, fit):
            return dict(boxes=[[i, *raw['boxes'][i]] for i in members],
                        members=members, line=fit['line'], integer_args=[1, 1],
                        float_args=[fit['angle'], .6, 0, .1])

        for group in groups:
            if len(group) == 1:
                append(raw['boxes'][group[0]], group)
                continue
            boxes = [[i, *raw['boxes'][i]] for i in group]
            fitted = (ransac(dict(boxes=boxes, members=group, integer_args=[minimum, 25],
                                  float_args=[.55, .9, .5])) if args.recompute_ransac
                      else consensus[(raw['tag'], boxes_key(boxes))])
            inliers = fitted['inliers']
            if not inliers:
                continue
            if len(inliers) == 1:
                append(raw['boxes'][inliers[0]], inliers)
                continue
            fitted = {**fitted, 'line': [float(F(v)) for v in fitted['line']], 'angle': float(F(fitted['angle']))}
            candidate = rectangle(rectangle_row(inliers, fitted))
            height, variance, _, top_variance, _, bottom_variance, angle_variance = map(F, candidate['statistics'])
            ratio = F(variance/height)
            spread = F(F(F(candidate['box'][3])/height)+F(top_variance/height)+F(bottom_variance/height))
            partial = len(inliers) < len(group)
            split = (partial or (angle_variance > .001 and ratio < 1 and spread > 2.5)
                     or (ratio > 6 and spread > 4))
            if not split:
                append(candidate['box'], inliers)
                continue
            split_calls += 1
            if len(group) <= minimum:
                segments = [[i] for i in group]
            else:
                if features is None:
                    normalized = normalize_orientation(raw)
                    components = overlap_components(normalized['boxes'])
                    features = [cluster_features(normalized['boxes'], raw['scores'], c, normalized['rotated']) for c in components]
                anchors = {c['extreme_ids'][2] for c in features if set(c['members']).issubset(group)}
                segments = piecewise(boxes, group, anchors)
            for segment in segments:
                if len(segment) == 1:
                    append(raw['boxes'][segment[0]], segment)
                elif segment:
                    fit = segment_fit([[i, *raw['boxes'][i]] for i in segment])
                    append(rectangle(rectangle_row(segment, fit))['box'], segment)
        matched = False
        matches = postfit.get((raw['tag'], integer_key(output)), [])
        angle_error = None
        final_matches = False
        final_sets_match = False
        if matches:
            def error(native):
                return max((abs(a['box'][4]-b['box'][4]) for a, b in zip(output, native['items'])), default=0)
            native, order = min(matches, key=lambda entry: error(entry[0]))
            angle_error = error(native)
            matched = angle_error < .0001
            if args.stable_area_sort:
                order = sorted(range(len(output)), key=lambda i: -output[i]['box'][2]*output[i]['box'][3])
            elif args.recompute_area_sort:
                order = area_order([i['box'][2]*i['box'][3] for i in output])
            kept = suppress(output, order)
            actual_groups = [memberships[i] for i in kept]
            actual_items = [output[i] for i in kept]
            expected_groups = expected['groups']
            def canonical(items, gs):
                return sorted((tuple(sorted(g)), tuple(item['box'][:4])) for item, g in zip(items, gs))
            final_sets_match = canonical(actual_items, actual_groups) == canonical(expected['items'], expected_groups)
            final_matches = (actual_groups == expected_groups and
                             integer_key(actual_items) == integer_key(expected['items']) and
                             max((abs(a['box'][4]-b['box'][4]) for a, b in zip(actual_items, expected['items'])), default=0) < .0001)
        rows.append(dict(file=raw['tag'], index=raw['index'], initial_groups=len(groups),
                         pre_nms=len(output), expected_final=len(expected['items']), split_calls=split_calls,
                         pre_nms_matched=matched, max_angle_error=angle_error, final_matched=final_matches,
                         final_sets_match=final_sets_match, ordered_groups_matched=ordered_groups_matched,
                         actual_pre_nms=output if not matched else None,
                         actual_memberships=memberships if not final_matches else None))
    report = dict(captures=len(rows), initial_groups=sum(r['initial_groups'] for r in rows),
                  pre_nms=sum(r['pre_nms'] for r in rows), expected_final=sum(r['expected_final'] for r in rows),
                  split_calls=sum(r['split_calls'] for r in rows),
                  pre_nms_mismatches=sum(not r['pre_nms_matched'] for r in rows),
                  final_mismatches=sum(not r['final_matched'] for r in rows),
                  final_set_mismatches=sum(not r['final_sets_match'] for r in rows),
                  ordered_textflow_mismatches=sum(not r['ordered_groups_matched'] for r in rows),
                  all_matched=all(r['pre_nms_matched'] and r['final_matched'] and r['ordered_groups_matched'] for r in rows),
                  fitting='reconstructed' if args.recompute_ransac else 'captured native coefficients',
                  textflow='reconstructed' if args.recompute_textflow else 'captured native groups',
                  area_sort=('reconstructed libc++ introsort' if args.recompute_area_sort else
                             'stable descending' if args.stable_area_sort else 'captured native order'),
                  scope='Proposal grouping and fitting policy; sources of grouping, consensus coefficients and sort order are identified separately. Piecewise segments/coefficients and rectangles are recomputed. No end-to-end OCR claim.', cases=rows)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2)+'\n')
    print(json.dumps({k: v for k, v in report.items() if k != 'cases'}, indent=2))


if __name__ == '__main__':
    main()
