"""極AI 自作言語モデル: 文字単位 Transformer をゼロから学習する。
使い方: python train.py corpus.txt out_dir minutes
"""
import json, math, os, struct, sys, time
import torch, torch.nn as nn, torch.nn.functional as F

torch.manual_seed(0)
torch.set_num_threads(os.cpu_count())
D, L, H, CTX = 256, 6, 8, 256
HD = D // H
FF = 704

text = open(sys.argv[1], encoding='utf-8').read()
out = sys.argv[2]; os.makedirs(out, exist_ok=True)
minutes = float(sys.argv[3])
chars = ['<unk>'] + sorted(set(text))
stoi = {c: i for i, c in enumerate(chars)}
V = len(chars)
data = torch.tensor([stoi[c] for c in text], dtype=torch.long)
n = int(len(data) * 0.98)
train, val = data[:n], data[n:]


def rope(T):
    inv = 1.0 / (10000 ** (torch.arange(0, HD, 2).float() / HD))
    f = torch.outer(torch.arange(T).float(), inv)
    return f.cos(), f.sin()


def apply_rope(x, cos, sin):  # x: B,H,T,HD  (前半/後半ペア方式)
    x1, x2 = x[..., :HD // 2], x[..., HD // 2:]
    return torch.cat([x1 * cos - x2 * sin, x1 * sin + x2 * cos], -1)


class RMS(nn.Module):
    def __init__(s): super().__init__(); s.w = nn.Parameter(torch.ones(D))
    def forward(s, x): return x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + 1e-5) * s.w


class Block(nn.Module):
    def __init__(s):
        super().__init__()
        s.n1, s.n2 = RMS(), RMS()
        s.qkv = nn.Linear(D, 3 * D, bias=False); s.o = nn.Linear(D, D, bias=False)
        s.g = nn.Linear(D, FF, bias=False); s.u = nn.Linear(D, FF, bias=False); s.d = nn.Linear(FF, D, bias=False)

    def forward(s, x, cos, sin):
        B, T, _ = x.shape
        q, k, v = s.qkv(s.n1(x)).view(B, T, 3, H, HD).permute(2, 0, 3, 1, 4)
        q, k = apply_rope(q, cos, sin), apply_rope(k, cos, sin)
        a = F.scaled_dot_product_attention(q, k, v, is_causal=True)
        x = x + s.o(a.transpose(1, 2).reshape(B, T, D))
        h = s.n2(x)
        return x + s.d(F.silu(s.g(h)) * s.u(h))


class LM(nn.Module):
    def __init__(s):
        super().__init__()
        s.emb = nn.Embedding(V, D)
        s.blocks = nn.ModuleList(Block() for _ in range(L))
        s.nf = RMS()
        nn.init.normal_(s.emb.weight, std=0.02)
        for b in s.blocks:
            for m in (b.o, b.d): nn.init.normal_(m.weight, std=0.02 / math.sqrt(2 * L))

    def forward(s, idx):
        cos, sin = rope(idx.shape[1])
        x = s.emb(idx)
        for b in s.blocks: x = b(x, cos, sin)
        return s.nf(x) @ s.emb.weight.T  # 入出力の重み共有


model = LM()
print('params', sum(p.numel() for p in model.parameters()) / 1e6, 'M  vocab', V, flush=True)
opt = torch.optim.AdamW(model.parameters(), lr=1e-3, betas=(0.9, 0.95), weight_decay=0.1)
BS = 24


def batch(src):
    i = torch.randint(len(src) - CTX - 1, (BS,))
    x = torch.stack([src[j:j + CTX] for j in i]); y = torch.stack([src[j + 1:j + CTX + 1] for j in i])
    return x, y


@torch.no_grad()
def evaluate():
    model.eval(); ls = [F.cross_entropy(model(x).view(-1, V), y.view(-1)).item() for x, y in (batch(val) for _ in range(20))]
    model.train(); return sum(ls) / len(ls)


@torch.no_grad()
def sample(prompt, n=80, temp=0.8):
    model.eval(); idx = torch.tensor([[stoi.get(c, 0) for c in prompt]])
    for _ in range(n):
        p = F.softmax(model(idx[:, -CTX:])[0, -1] / temp, -1)
        idx = torch.cat([idx, torch.multinomial(p, 1)[None]], 1)
    model.train(); return ''.join(chars[i] for i in idx[0].tolist())


def export():
    with open(f'{out}/vocab.json', 'w', encoding='utf-8') as f:
        json.dump({'chars': chars, 'D': D, 'L': L, 'H': H, 'FF': FF, 'CTX': CTX}, f, ensure_ascii=False)
    sd = model.state_dict()
    order = ['emb.weight'] + [f'blocks.{i}.{k}' for i in range(L) for k in
                              ('n1.w', 'qkv.weight', 'o.weight', 'n2.w', 'g.weight', 'u.weight', 'd.weight')] + ['nf.w']
    with open(f'{out}/weights.bin', 'wb') as f:
        for k in order: f.write(sd[k].to(torch.float16).contiguous().numpy().tobytes())
    torch.save(sd, f'{out}/ckpt.pt')


t0 = time.time(); total = minutes * 60; step = 0; warm = 200
while time.time() - t0 < total:
    frac = (time.time() - t0) / total
    lr = 1e-3 * min(1, (step + 1) / warm) * (0.1 + 0.9 * 0.5 * (1 + math.cos(math.pi * frac)))
    for g in opt.param_groups: g['lr'] = lr
    x, y = batch(train)
    loss = F.cross_entropy(model(x).view(-1, V), y.view(-1))
    opt.zero_grad(set_to_none=True); loss.backward()
    torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0); opt.step(); step += 1
    if step % 100 == 0:
        print(f'step {step} {int(time.time() - t0)}s loss {loss.item():.3f} val {evaluate():.3f}', flush=True)
    if step % 500 == 0:
        print(sample('吾輩は'), flush=True); export()
export()
print('FINAL val', evaluate())
for p in ['吾輩は', '今日は', '東京の']: print(sample(p, 120))
