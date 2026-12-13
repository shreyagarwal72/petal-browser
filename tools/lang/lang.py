"""
Ark's translations. English is written in the code and marked with .t ("Settings".t, "Closed %s".t(title));
every other language is a JSON file in app/src/main/assets/lang/ that maps each English text to its own.

  python tools/lang/lang.py keys            list every marked text, one JSON string per line
  python tools/lang/lang.py check [code]    what a language is missing, no longer needs, or got wrong
  python tools/lang/lang.py todo <code>     the missing texts of a language as a JSON object to fill in

Run it from the repository root. A text that a language doesn't have is shown in English.
"""
import glob
import json
import os
import re
import sys

SRC = 'app/src/main/java/dev/vis/ark/'
OUT = 'app/src/main/assets/lang/'
BS = chr(92)


def literals(src):
    """Kotlin string literals outside comments: (start, end)."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            j = src.find('\n', i)
            i = n if j < 0 else j
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2)
            i = n if j < 0 else j + 2
        elif c == "'":
            j = i + 1
            while j < n and src[j] != "'":
                j += 2 if src[j] == BS else 1
            i = j + 1
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j
            # A raw string isn't a text itself, but the ${...} inside it can hold marked ones.
            k = src.find('${', i + 3, j)
            while k >= 0:
                d = 1
                e = k + 2
                while e < j and d > 0:
                    d += (src[e] == '{') - (src[e] == '}')
                    e += 1
                out.extend((a + k + 2, b + k + 2) for (a, b) in literals(src[k + 2:e - 1]))
                k = src.find('${', e, j)
            i = j + 3
        elif c == '"':
            j = i + 1
            while j < n and src[j] != '"':
                if src[j] == BS:
                    j += 2
                elif src[j] == '$' and src[j + 1:j + 2] == '{':
                    d = 1
                    j += 2
                    while j < n and d > 0:
                        if src[j] == '"':
                            j += 1
                            while j < n and src[j] != '"':
                                j += 2 if src[j] == BS else 1
                        elif src[j] == '{':
                            d += 1
                        elif src[j] == '}':
                            d -= 1
                        j += 1
                else:
                    j += 1
            out.append((i, j + 1))
            i = j + 1
        else:
            i += 1
    return out


ESCAPES = {'n': '\n', 't': '\t', '"': '"', "'": "'", BS: BS, '$': '$'}


def unescape(body):
    """The text a Kotlin literal stands for."""
    out = []
    i = 0
    while i < len(body):
        c = body[i]
        if c == BS and i + 1 < len(body):
            e = body[i + 1]
            if e == 'u':
                out.append(chr(int(body[i + 2:i + 6], 16)))
                i += 6
                continue
            out.append(ESCAPES.get(e, e))
            i += 2
            continue
        out.append(c)
        i += 1
    return ''.join(out)


def keys():
    """Every marked text -> the files it is in."""
    found = {}
    for f in sorted(glob.glob(SRC + '**/*.kt', recursive=True)):
        src = open(f, encoding='utf-8').read().replace('\r\n', '\n')
        for (a, b) in literals(src):
            if src[b:b + 2] == '.t' and not (src[b + 2:b + 3].isalnum() or src[b + 2:b + 3] == '_'):
                found.setdefault(unescape(src[a + 1:b - 1]), []).append(f.replace(BS, '/').split(SRC)[1])
    return found


def slots(s):
    """The %s / %d / %1$s placeholders of a text, as a sorted list of their types."""
    return sorted(m.group(2) for m in re.finditer(r'%(\d+\$)?([sdf]|,d|\.\df)', s.replace('%%', '')))


def load(code):
    p = OUT + code + '.json'
    return json.load(open(p, encoding='utf-8')) if os.path.exists(p) else {}


def check(code):
    k = keys()
    table = load(code)
    missing = [s for s in k if s not in table]
    stale = [s for s in table if s not in k]
    wrong = [s for s in table if s in k and slots(s) != slots(table[s])]
    print('%s: %d texts, %d translated, %d missing, %d no longer used, %d with the wrong placeholders'
          % (code, len(k), len(k) - len(missing), len(missing), len(stale), len(wrong)))
    for s in missing:
        print('  missing  ' + json.dumps(s, ensure_ascii=False))
    for s in stale:
        print('  unused   ' + json.dumps(s, ensure_ascii=False))
    for s in wrong:
        print('  wrong    ' + json.dumps(s, ensure_ascii=False) + ' -> ' + json.dumps(table[s], ensure_ascii=False))
    return not (missing or wrong)


if __name__ == '__main__':
    cmd = sys.argv[1] if len(sys.argv) > 1 else 'check'
    sys.stdout.reconfigure(encoding='utf-8')
    if cmd == 'keys':
        for s in keys():
            print(json.dumps(s, ensure_ascii=False))
    elif cmd == 'todo':
        table = load(sys.argv[2])
        print(json.dumps({s: '' for s in keys() if s not in table}, ensure_ascii=False, indent=0))
    else:
        codes = sys.argv[2:] or [os.path.basename(p)[:-5] for p in sorted(glob.glob(OUT + '*.json'))]
        ok = all([check(c) for c in codes])
        sys.exit(0 if ok else 1)
