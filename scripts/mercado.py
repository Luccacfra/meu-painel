#!/usr/bin/env python3
"""Gera data/mercado.json (CDI, Selic, IPCA, TR, Tesouro Direto, Ibovespa e ativos).

Só biblioteca padrão. Se uma fonte falhar, mantém o valor anterior daquela parte.
Nunca grava arquivo vazio ou quebrado; só grava se algo mudou.

Uso:
  python3 scripts/mercado.py                 # internet
  python3 scripts/mercado.py --offline DIR   # lê respostas salvas (fixtures) de DIR
"""
import argparse, csv, io, json, math, os, sys, tempfile, time, urllib.parse, urllib.request
from datetime import date, datetime, timedelta, timezone

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UA = 'Mozilla/5.0 (compatible; meu-painel-mercado/1.0)'
SGS = 'https://api.bcb.gov.br/dados/serie/bcdata.sgs.{n}/dados/ultimos/{k}?formato=json'
TD_DATASET = 'df56aa42-484a-4a59-8184-7676580c81e3'
TD_CSV = ('https://www.tesourotransparente.gov.br/ckan/dataset/' + TD_DATASET +
          '/resource/796d2059-14e9-44e3-80c9-2d9e30b405c1/download/PrecoTaxaTesouroDireto.csv')
TD_CKAN = 'https://www.tesourotransparente.gov.br/ckan/api/3/action/package_show?id=' + TD_DATASET
YAHOO = 'https://query1.finance.yahoo.com/v8/finance/chart/{t}?range=1y&interval=1d'
BRAPI = 'https://brapi.dev/api/quote/{t}'
BRAPI_LIVRES = {'PETR4', 'VALE3', 'ITUB4', 'MGLU3'}  # funcionam sem token

TICKERS = {
    'BOVA11': 'ETF Ibovespa', 'IVVB11': 'ETF S&P 500 (EUA)', 'SMAL11': 'ETF Small Caps',
    'HASH11': 'ETF Criptomoedas', 'MXRF11': 'FII Maxi Renda', 'KNRI11': 'FII Kinea Renda',
    'HGLG11': 'FII CSHG Logística', 'PETR4': 'Petrobras PN', 'VALE3': 'Vale ON', 'ITUB4': 'Itaú Unibanco PN',
}

OFFLINE = None
log = lambda *a: print(*a, file=sys.stderr)


def baixa(chave, url, timeout=40):
    """Bytes da URL, ou do fixture <chave> no modo offline."""
    if OFFLINE is not None:
        p = os.path.join(OFFLINE, chave)
        if not os.path.exists(p):
            raise IOError('sem fixture ' + chave)
        with open(p, 'rb') as f:
            return f.read()
    erro = None
    for tent in range(4):
        # 1ª tentativa: pedido simples (o que funcionou); depois sem cache e com parâmetro novo
        h = {'User-Agent': UA, 'Accept': '*/*'}
        u = url
        if tent:
            h.update({'Cache-Control': 'no-cache', 'Pragma': 'no-cache'})
            u = url + ('&' if '?' in url else '?') + '_=%d' % int(time.time() * 1000)
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers=h), timeout=timeout) as r:
                b = r.read()
            if r.status == 200 and b.strip():
                return b
            erro = IOError('http %s, %d bytes' % (r.status, len(b)))
        except Exception as e:
            erro = e
        time.sleep(3 * (tent + 1))
    raise erro


def num(s):
    """'1.234,56' / '0,05' / '13.65' -> float (ou None)."""
    if s is None:
        return None
    if isinstance(s, (int, float)):
        return float(s) if math.isfinite(s) else None
    s = str(s).strip()
    if not s:
        return None
    if ',' in s:
        s = s.replace('.', '').replace(',', '.')
    try:
        v = float(s)
        return v if math.isfinite(v) else None
    except ValueError:
        return None


def iso(d):  # 'dd/mm/aaaa' -> 'aaaa-mm-dd'
    d, m, a = d.strip().split('/')
    return '%04d-%02d-%02d' % (int(a), int(m), int(d))


def sgs(n, k):
    j = json.loads(baixa('sgs%d.json' % n, SGS.format(n=n, k=k)).decode('utf-8'))
    out = [(iso(x['data']), num(x['valor'])) for x in j if num(x.get('valor')) is not None]
    if not out:
        raise ValueError('série %d vazia' % n)
    return sorted(out)


# ---------- Banco Central ----------
def pega_cdi():
    d, v = sgs(12, 5)[-1]
    if not 0 < v < 1:
        raise ValueError('CDI diário fora da faixa: %s' % v)
    return {'aa': round(((1 + v / 100) ** 252 - 1) * 100, 2), 'dia': v, 'data': d}


def pega_selic():
    d, v = sgs(432, 1)[-1]
    if not 0 < v < 100:
        raise ValueError('Selic fora da faixa')
    return {'meta': v, 'data': min(d, date.today().isoformat())}  # a série traz datas futuras (vigência)


def pega_ipca():
    s = sgs(433, 12)
    if len(s) < 12:
        raise ValueError('IPCA com menos de 12 meses')
    f = 1.0
    for _, v in s[-12:]:
        f *= 1 + v / 100
    return {'m12': round((f - 1) * 100, 2), 'mes': s[-1][1], 'ref': s[-1][0][:7]}


def pega_tr():
    if OFFLINE is not None:
        d, v = sgs(226, 1)[-1]
    else:
        fim = date.today(); ini = fim - timedelta(days=45)
        dados = json.loads(baixa('sgs226', 'https://api.bcb.gov.br/dados/serie/bcdata.sgs.226/dados?formato=json&dataInicial=%s&dataFinal=%s'
                                 % (ini.strftime('%d/%m/%Y'), fim.strftime('%d/%m/%Y'))).decode('utf-8'))
        x = dados[-1]; d, v = iso(x['data']), num(x['valor'])
    if not -1 < v < 5:
        raise ValueError('TR fora da faixa')
    return {'mes': v, 'data': d}


# ---------- Tesouro Direto ----------
def tipo_td(nome):
    n = nome.lower()
    if 'igp' in n:
        return None  # IGP-M+ não é mais vendido
    if 'selic' in n or 'lft' in n:
        return 'selic'
    if 'renda+' in n:
        return 'renda'
    if 'educa+' in n:
        return 'educa'
    if 'ipca' in n or 'ntn-b' in n:
        return 'ipca'
    if 'prefixado' in n or 'ltn' in n or 'ntn-f' in n:
        return 'pre'
    return None


def minimo(pu):
    """Compra mínima: 1% do título, respeitando R$ 30 (sobe de 1% em 1%)."""
    c = pu * 0.01
    if c <= 0:
        return None
    return round(c if c >= 30 else math.ceil(30 / c - 1e-9) * c, 2)


def csv_tesouro():
    try:
        return baixa('tesouro.csv', TD_CSV, timeout=120)
    except Exception as e:  # o endereço do arquivo mudou? pergunta ao catálogo (CKAN)
        log('tesouro csv:', e, '- tentando CKAN')
        j = json.loads(baixa('ckan.json', TD_CKAN).decode('utf-8'))
        urls = [r.get('url', '') for r in j['result']['resources']]
        url = next(u for u in urls if 'PrecoTaxaTesouroDireto' in u and u.lower().endswith('.csv'))
        return baixa('tesouro.csv', url, timeout=120)


def pega_tesouro(hoje):
    raw = csv_tesouro()
    try:
        txt = raw.decode('utf-8-sig')
    except UnicodeDecodeError:
        txt = raw.decode('latin-1')
    rd = csv.reader(io.StringIO(txt), delimiter=';')
    cab = [c.strip().lower() for c in next(rd)]
    col = lambda nome: cab.index(nome)
    iT, iV, iB = col('tipo titulo'), col('data vencimento'), col('data base')
    iTx, iPu = col('taxa compra manha'), col('pu compra manha')
    ult = {}  # (tipo, venc) -> (data base, taxa, pu)
    for r in rd:
        if len(r) <= max(iT, iV, iB, iTx, iPu):
            continue
        try:
            venc, base = iso(r[iV]), iso(r[iB])
        except Exception:
            continue
        k = (r[iT].strip(), venc)
        if k not in ult or base > ult[k][0]:
            ult[k] = (base, num(r[iTx]), num(r[iPu]))
    if not ult:
        raise ValueError('CSV do Tesouro sem linhas')
    dmax = max(v[0] for v in ult.values())
    out = []
    for (nome, venc), (base, taxa, pu) in ult.items():
        tp = tipo_td(nome)
        # só os que estão à venda no último dia e ainda não venceram
        if not tp or base != dmax or venc <= hoje or not pu or pu <= 0 or taxa is None:
            continue
        # Renda+ e Educa+ levam no nome o ano em que começam a pagar (20 e 5 anos antes do fim)
        ano = int(venc[:4]) - {'renda': 19, 'educa': 4}.get(tp, 0)
        t = {'nome': '%s %d' % (nome, ano), 'tipo': tp, 'venc': venc,
             'taxa': round(taxa, 2), 'preco': round(pu, 2), 'min': minimo(pu), 'data': base}
        if tp in ('renda', 'educa'):
            t['inicio'] = '%d-01-15' % ano
        out.append(t)
    if not out:
        raise ValueError('nenhum título à venda')
    ordem = ['selic', 'pre', 'ipca', 'renda', 'educa']
    return sorted(out, key=lambda x: (ordem.index(x['tipo']), x['venc'], x['nome']))


# ---------- Bolsa ----------
def yahoo(t):
    s = t if t.startswith('^') else t + '.SA'
    j = json.loads(baixa('yahoo_%s.json' % s, YAHOO.format(t=urllib.parse.quote(s))).decode('utf-8'))
    r = j['chart']['result'][0]
    meta, ts = r.get('meta', {}), r.get('timestamp') or []
    cl = (r.get('indicators', {}).get('quote') or [{}])[0].get('close') or []
    pts = [(a, b) for a, b in zip(ts, cl) if b is not None]
    if not pts:
        raise ValueError('sem cotações')
    preco = num(meta.get('regularMarketPrice')) or pts[-1][1]
    ult_ts = meta.get('regularMarketTime') or pts[-1][0]
    ant = pts[-2][1] if len(pts) > 1 else None
    if len(pts) > 1 and abs(pts[-1][1] - preco) > 1e-9 and pts[-1][0] < ult_ts - 3600 * 12:
        ant = pts[-1][1]  # o último fechamento ainda não entrou na série
    d = datetime.fromtimestamp(ult_ts, timezone.utc).strftime('%Y-%m-%d')
    return {'nome': meta.get('shortName') or meta.get('longName') or t, 'preco': round(preco, 2),
            'var': round((preco / ant - 1) * 100, 2) if ant else None,
            'var12m': round((preco / pts[0][1] - 1) * 100, 2), 'data': d}


def brapi(t, token):
    url = BRAPI.format(t=t) + ('?token=' + urllib.parse.quote(token) if token else '')
    j = json.loads(baixa('brapi_%s.json' % t, url).decode('utf-8'))
    q = j['results'][0]
    p = num(q.get('regularMarketPrice'))
    if not p:
        raise ValueError('sem preço')
    tm = q.get('regularMarketTime') or ''
    return {'nome': q.get('shortName') or q.get('longName') or t, 'preco': round(p, 2),
            'var': num(q.get('regularMarketChangePercent')), 'data': str(tm)[:10]}


def cotacao(t, token):
    erros = []
    fontes = [lambda: yahoo(t)]
    if token or t in BRAPI_LIVRES:
        fontes.insert(0 if token else 1, lambda: brapi(t, token))
    for f in fontes:
        try:
            q = f()
            if q['preco'] > 0 and len(q['data']) == 10:
                return q
        except Exception as e:
            erros.append(repr(e))
    raise IOError('; '.join(erros))


def lista_tickers(arq):
    ts = list(TICKERS)
    try:
        with open(arq, encoding='utf-8') as f:
            for ln in f:
                t = ln.split('#')[0].strip().upper()
                if t and t.replace('^', '').isalnum() and len(t) <= 12 and t not in ts:
                    ts.append(t)
    except FileNotFoundError:
        pass
    return ts[:40]


# ---------- montagem ----------
def valido(m):
    try:
        ok = (m['cdi']['aa'] > 0 and m['selic']['meta'] > 0 and isinstance(m['ipca']['m12'], (int, float))
              and isinstance(m['tr']['mes'], (int, float)) and isinstance(m['tesouro'], list)
              and isinstance(m['indices'], dict) and isinstance(m['ativos'], dict))
        json.dumps(m, allow_nan=False)
        return ok
    except Exception:
        return False


def main():
    global OFFLINE
    ap = argparse.ArgumentParser()
    ap.add_argument('--offline', help='pasta com respostas salvas')
    ap.add_argument('--out', default=os.path.join(RAIZ, 'data', 'mercado.json'))
    ap.add_argument('--tickers', default=os.path.join(RAIZ, 'data', 'tickers.txt'))
    ap.add_argument('--hoje', help='data de hoje (testes), aaaa-mm-dd')
    a = ap.parse_args()
    OFFLINE = a.offline
    hoje = a.hoje or date.today().isoformat()
    token = os.environ.get('BRAPI_TOKEN', '').strip()

    try:
        with open(a.out, encoding='utf-8') as f:
            ant = json.load(f)
        if not isinstance(ant, dict):
            ant = {}
    except Exception:
        ant = {}
    # dados de exemplo (semente) nunca são reaproveitados como se fossem reais
    novo = {} if ant.get('exemplo') else {k: v for k, v in ant.items() if k not in ('atualizado', 'exemplo')}
    novo.setdefault('indices', {})
    novo.setdefault('ativos', {})
    falhas = []

    for chave, f in (('cdi', pega_cdi), ('selic', pega_selic), ('ipca', pega_ipca), ('tr', pega_tr),
                     ('tesouro', lambda: pega_tesouro(hoje))):
        try:
            novo[chave] = f()
        except Exception as e:
            falhas.append(chave)
            log('falhou %s: %r (mantém o anterior)' % (chave, e))
    # TR é secundária: sem ela, usa uma estimativa marcada, sem travar o resto
    if 'tr' not in novo:
        novo['tr'] = {'mes': 0.15, 'data': hoje, 'estimado': True}
    if isinstance(novo.get('tesouro'), list):  # tira os que venceram desde a última vez
        novo['tesouro'] = [t for t in novo['tesouro'] if t.get('venc', '') > hoje]

    try:
        q = yahoo('^BVSP')
        novo['indices']['ibov'] = {'pontos': round(q['preco']), 'var': q['var'], 'var12m': q['var12m'], 'data': q['data']}
    except Exception as e:
        falhas.append('ibov')
        log('falhou ibov: %r' % e)

    ts = lista_tickers(a.tickers)
    for t in ts:
        try:
            q = cotacao(t, token)
            q['nome'] = TICKERS.get(t) or q['nome']
            novo['ativos'][t] = q
        except Exception as e:
            falhas.append(t)
            log('falhou %s: %s' % (t, e))
    # tira ativos que saíram da lista
    novo['ativos'] = {k: v for k, v in novo['ativos'].items() if k in ts}

    if not valido(novo):
        log('dados incompletos; não grava. Falhas:', ', '.join(falhas))
        return 1 if not ant else 0

    sem_data = lambda m: {k: v for k, v in m.items() if k not in ('atualizado', 'exemplo', 'falhas')}
    if sem_data(novo) == sem_data(ant) and not ant.get('exemplo'):
        log('nada mudou')
        return 0
    novo['falhas'] = falhas
    saida = {'atualizado': datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace('+00:00', 'Z')}
    saida.update(novo)
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=os.path.dirname(os.path.abspath(a.out)), suffix='.tmp')
    with os.fdopen(fd, 'w', encoding='utf-8') as f:
        json.dump(saida, f, ensure_ascii=False, indent=1, allow_nan=False)
        f.write('\n')
    os.replace(tmp, a.out)
    log('gravado %s (falhas: %s)' % (a.out, ', '.join(falhas) or 'nenhuma'))
    return 0


if __name__ == '__main__':
    sys.exit(main())
