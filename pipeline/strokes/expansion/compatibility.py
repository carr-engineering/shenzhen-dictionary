"""Keep the ten-stroke compatibility form of U+2F8E0 distinct from its NFC result."""

from engine import Plan,Part

TARGET='枅'
CODE='1234112112'
ART='beea21b453bf3e90a64f727954a22666d0290167885b1a201062c4030b751b22'
NOTE=(
    'U+2F8E0 uses 木 and 幵. Its NFC mapping to U+6785 would select an eight-stroke form. '
    'Use the ten-stroke Unihan count and Rime sequence, with two 干 uprights. '
    'The alternative 幵 with a left fall at the third stroke is listed by Wu. '
    'Inspected the Japanese AnimCJK 幵 donor and the tree radical against GlyphWiki u2f8e0 and BabelStone Han. '
    'The target is absent from the comparison model, so the fine checks use 木, 干 and 干 separately. '
    'https://www.kangxizidian.net.cn/kangxi/194784.html'
)


def plan():
    parts=[(Part('木','材',(0,1,2,3)),(31,390,55,966)),
           (Part('干','幵',(0,1,2)),(402,674,125,934)),
           (Part('干','幵',(3,4,5)),(682,1000,110,951))]
    return Plan(parts,[(i,j) for i,(part,_) in enumerate(parts) for j in range(len(part.indices))])


def verify(inputs,tracer,record,row):
    from correspondence import segment_spans
    from crosscheck import number
    from spatial_check import check_relations
    from quality import ink
    spans=segment_spans(inputs.shapes,'u2f8e0')
    refs='木干干'
    features=[tracer.comp.expand(c,'G') for c in refs]
    independently_checked=''.join(number(f) for group in features for f in group)
    structure=[(('⿲',i),)+s for i,c in enumerate(refs) for s in tracer.rel.structure(c,'G')]
    pairs,errors,unknown=check_relations(structure,CODE,record['medians'])
    font=tracer.font.match(TARGET,record)
    if (row['sha256']!=ART or row['flags']!=['regional'] or ink(record) or row['code']!=CODE or
        inputs.totals[TARGET]!=10 or CODE not in inputs.refs[TARGET] or
        spans!=[('木',0,4),('干',4,7),('干',7,10),('幵',4,10),(TARGET,0,10)] or
        '112112' not in inputs.refs['幵'] or '1234' not in inputs.wu['木'] or
        '112' not in inputs.wu['干'] or independently_checked!=CODE or
        errors or unknown or not font or font[0]>4.25 or font[1]>12):
        raise ValueError('invalid compatibility form')
    return {'pairs':pairs,'babel':font,'basis':refs}
