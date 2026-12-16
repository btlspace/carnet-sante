# Transforme chaque écran de la maquette (.dc.html) en page HTML statique, sans le moteur de l'artefact.
# Usage : python3 scripts/maquette/statique.py <source> <sortie> <police figtree.ttf>
import json, re, sys, os, html
src, out, font = sys.argv[1], sys.argv[2], os.path.abspath(sys.argv[3])  # chemin absolu : l'URL file:// d'un chemin relatif ne charge pas la police
os.makedirs(out + '/static', exist_ok=True)
fontface = "<style>@font-face{font-family:'Figtree';src:url('file://%s') format('truetype');font-weight:300 900}</style>" % font
for f in sorted(os.listdir(src)):
    if not f.endswith('.dc.html'): continue
    t = open(os.path.join(src, f), encoding='utf-8').read()
    m = re.search(r'<helmet>(.*?)</helmet>', t, re.S)
    head = m.group(1) if m else ''
    head = re.sub(r'<link[^>]*fonts.googleapis[^>]*>', '', head)
    b = re.search(r'<x-dc>(.*)</x-dc>', t, re.S).group(1)
    b = re.sub(r'<helmet>.*?</helmet>', '', b, flags=re.S)
    def scif(mm):
        return mm.group(2) if 'true' in mm.group(1) else ''
    for _ in range(3):
        b = re.sub(r'<sc-if[^>]*hint-placeholder-val="\{\{\s*(\w+)\s*\}\}"[^>]*>((?:(?!<sc-if).)*?)</sc-if>', lambda mm: mm.group(2) if mm.group(1)=='true' else '', b, flags=re.S)
    b = re.sub(r'\s(on\w+)="\{\{[^}]*\}\}"', '', b)
    page = '<!doctype html><html lang="fr"><head><meta charset="utf-8">%s%s</head><body style="margin:0">%s</body></html>' % (fontface, head, b)
    open(os.path.join(out, 'static', f.replace('.dc.html', '.html')), 'w', encoding='utf-8').write(page)
print('ok')
