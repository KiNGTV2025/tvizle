# Ekranda gorunen "MeeTube" yazilarini "UmitTube" (Ü ile) yapar; kod adlarina dokunmaz.
import pathlib, re
AD = re.compile(r'MeeTube(?![A-Za-z])')
STR = re.compile(r'"(?:\\.|[^"\\\n])*"')
n = 0
for root in ('mobile/src', 'common/src'):
    for p in pathlib.Path(root).rglob('*'):
        if p.suffix not in ('.java', '.kt', '.xml') or not p.is_file():
            continue
        s = p.read_text(encoding='utf-8')
        if p.suffix == '.xml':
            if 'strings' in p.name:
                new = AD.sub('ÜmitTube', s)
            else:
                new = re.sub(r'(android:(?:text|label|title|summary|hint|contentDescription)=")([^"@]*)"',
                             lambda m: m[1] + AD.sub('ÜmitTube', m[2]) + '"', s)
        else:
            # HTTP kimlik basliklari ASCII kalmali
            new = '\n'.join(l if ('AGENT' in l or 'User-Agent' in l) else
                            STR.sub(lambda m: AD.sub('ÜmitTube', m[0]), l)
                            for l in s.split('\n'))
        if new != s:
            p.write_text(new, encoding='utf-8')
            n += 1
print('degisen dosya:', n)
assert n
