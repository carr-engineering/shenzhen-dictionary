# SPDX-License-Identifier: Apache-2.0 WITH LLVM-exception
# Adapted from LLVM libc++ __algorithm/sort.h (non-branchless introsort).
# Part of the LLVM Project; license: https://llvm.org/LICENSE.txt
"""Reproduce native descending-area tie order without calling a platform sort.

Evaluation reference. The heap fallback is deliberately unsupported until it
has a native fixture; every currently captured case stays within introsort.
"""


def area_order(areas):
    order = list(range(len(areas)))

    def less(a, b):
        return areas[a] > areas[b]

    def swap(a, b):
        order[a], order[b] = order[b], order[a]

    def sort3(x, y, z):
        if not less(order[y], order[x]):
            if not less(order[z], order[y]):
                return
            swap(y, z)
            if less(order[y], order[x]):
                swap(x, y)
        elif less(order[z], order[y]):
            swap(x, z)
        else:
            swap(x, y)
            if less(order[z], order[y]):
                swap(y, z)

    def tiny(first, last):
        count = last-first
        if count == 2:
            if less(order[first+1], order[first]):
                swap(first, first+1)
        elif count >= 3:
            sort3(first, first+1, first+2)
            for end in range(first+3, last):
                for k in range(end, first, -1):
                    if not less(order[k], order[k-1]):
                        break
                    swap(k, k-1)

    def insert(first, last, incomplete=False):
        if incomplete and last-first <= 5:
            tiny(first, last)
            return True
        count = 0
        start = first+1
        if incomplete:
            sort3(first, first+1, first+2)
            start = first+3
        for i in range(start, last):
            if less(order[i], order[i-1]):
                value = order[i]
                j = i
                while j > first and less(value, order[j-1]):
                    order[j] = order[j-1]
                    j -= 1
                order[j] = value
                count += 1
                if incomplete and count == 8:
                    return i+1 == last
        return True

    def partition(first, last, equals_left):
        begin = first
        pivot = order[first]
        if equals_left:
            if less(pivot, order[last-1]):
                first += 1
                while not less(pivot, order[first]):
                    first += 1
            else:
                first += 1
                while first < last and not less(pivot, order[first]):
                    first += 1
            if first < last:
                last -= 1
                while less(pivot, order[last]):
                    last -= 1
            while first < last:
                swap(first, last)
                first += 1
                while not less(pivot, order[first]):
                    first += 1
                last -= 1
                while less(pivot, order[last]):
                    last -= 1
            position = first-1
            if begin != position:
                order[begin] = order[position]
            order[position] = pivot
            return first, False
        first += 1
        while less(order[first], pivot):
            first += 1
        if begin == first-1:
            while first < last:
                last -= 1
                if less(order[last], pivot):
                    break
        else:
            last -= 1
            while not less(order[last], pivot):
                last -= 1
        already = first >= last
        while first < last:
            swap(first, last)
            first += 1
            while less(order[first], pivot):
                first += 1
            last -= 1
            while not less(order[last], pivot):
                last -= 1
        position = first-1
        if begin != position:
            order[begin] = order[position]
        order[position] = pivot
        return position, already

    def sort(first, last, depth, leftmost=True):
        while True:
            count = last-first
            if count <= 5:
                tiny(first, last)
                return
            if count < 24:
                # A bounded insertion produces the same moves as the native
                # unguarded insertion when the partition sentinel is valid.
                insert(first, last)
                return
            if depth == 0:
                raise ValueError('Native heap-sort fallback needs an independent fixture')
            depth -= 1
            half = count//2
            if count > 128:
                sort3(first, first+half, last-1)
                sort3(first+1, first+half-1, last-2)
                sort3(first+2, first+half+1, last-3)
                sort3(first+half-1, first+half, first+half+1)
                swap(first, first+half)
            else:
                sort3(first+half, first, last-1)
            if not leftmost and not less(order[first-1], order[first]):
                first, _ = partition(first, last, True)
                continue
            pivot, already = partition(first, last, False)
            if already:
                done_left = insert(first, pivot, True)
                if insert(pivot+1, last, True):
                    if done_left:
                        return
                    last = pivot
                    continue
                if done_left:
                    first = pivot+1
                    continue
            sort(first, pivot, depth, leftmost)
            leftmost = False
            first = pivot+1

    if order:
        sort(0, len(order), 2*(len(order).bit_length()-1))
    return order
