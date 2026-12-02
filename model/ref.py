# 書き出したfp16重みで PyTorch の参照ロジットを計算し ref.txt に保存
import sys, json, torch
sys.argv = [sys.argv[0], sys.argv[1], sys.argv[1], '0']
d = sys.argv[1]
src = open(__file__.replace('ref.py', 'train.py')).read()
src = src[:src.index('model = LM()')]
src = src.replace("text = open(sys.argv[1], encoding='utf-8').read()", "text = ''.join(json.load(open(d+'/vocab.json'))['chars'][1:])")
exec(src)
chars = json.load(open(d + '/vocab.json'))['chars']; stoi = {c: i for i, c in enumerate(chars)}; V = len(chars)
m = LM(); sd = torch.load(d + '/ckpt.pt'); m.load_state_dict({k: v.half().float() for k, v in sd.items()})
p = '吾輩は猫である。'
with torch.no_grad(): lg = m(torch.tensor([[stoi[c] for c in p]]))[0, -1]
open(d + '/ref.txt', 'w').write(p + '\n' + ' '.join(f'{x:.5f}' for x in lg.tolist()))
