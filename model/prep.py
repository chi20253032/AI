import glob, sys, unicodedata
out=[]
for f in sorted(glob.glob(sys.argv[1]+'/jeita/*.chasen')):
    cur=[]
    for line in open(f,encoding='utf-8',errors='ignore'):
        line=line.rstrip('\n')
        if line=='EOS':
            s=''.join(cur).strip('　 ')
            if s: out.append(s)
            cur=[]
        elif line: cur.append(line.split('\t')[0])
for f in glob.glob(sys.argv[1]+'/knbc/**/*.tsv',recursive=True):
    for line in open(f,encoding='euc-jp',errors='ignore'):
        p=line.rstrip('\n').split('\t')
        if len(p)>1 and len(p[1])>3: out.append(p[1])
text='\n'.join(out)
text=unicodedata.normalize('NFKC',text)
from collections import Counter
c=Counter(text);keep={ch for ch,n in c.items() if n>=3}
text=''.join(ch for ch in text if ch in keep)
open(sys.argv[2],'w').write(text)
print(len(text),'chars',len(set(text)),'unique')
