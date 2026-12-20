import concurrent.futures, csv, hashlib, pathlib, subprocess, urllib.request, zipfile
import numpy as np
from ai_edge_litert.interpreter import Interpreter
# Host-side baseline only; no recordings or models are shipped with the APK.
root = pathlib.Path('.')
dataset = 'https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6/'
expected = {
    'esc50.csv': 'ca660da60191a97de289983a05821c9382d852a38a2ba8428980816b68cf6246',
    'yamnet.tflite': '4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf',
}
for name, sha in expected.items():
    actual = hashlib.sha256((root / name).read_bytes()).hexdigest()
    if actual != sha:
        raise SystemExit(f'Unexpected SHA-256 for {name}: {actual}')

metadata = list(csv.DictReader(open('esc50.csv', encoding='utf-8')))
with zipfile.ZipFile('yamnet.tflite') as z:
    label_file = next(n for n in z.namelist() if 'label' in n.lower())
    labels = z.read(label_file).decode().splitlines()
foot = next(i for i, x in enumerate(labels) if x.strip().lower() == 'walk, footsteps')
groups = ('footsteps', 'door_wood_knock', 'door_wood_creaks', 'clock_tick','clapping','fireworks','breathing','rain','crow')
selection = []
for g in groups:
    for fold in range(1,6):
        rows = sorted((r for r in metadata if r['category']==g and int(r['fold'])==fold), key=lambda r:r['filename'])
        assert rows, g
        selection.extend(rows[:(5 if g == 'footsteps' else 2)])
root.joinpath('samples').mkdir(exist_ok=True)
def fetch(row):
    name=row['filename']
    p=root/'samples'/name
    if not p.exists() or p.stat().st_size<44:
        url=dataset + 'audio/' + name
        for i in range(2):
            try:
                with urllib.request.urlopen(url, timeout=17) as f:
                    raw=f.read()
                    if not raw.startswith(b'RIFF'): raise ValueError('invalid WAV')
                    p.write_bytes(raw)
                break
            except Exception:
                if i: raise
    data=subprocess.check_output(['ffmpeg','-v','error','-i',str(p),'-f','f32le','-ac','1','-ar','16000','pipe:1'])
    return row,np.frombuffer(data,dtype='<f4')
interp=Interpreter(model_path='yamnet.tflite',num_threads=2)
interp.allocate_tensors()
input, = interp.get_input_details()
output, = interp.get_output_details()
size=int(np.prod(input['shape']))
assert size==15600
def infer(samples):
    scores=[]
    for s in range(0,len(samples)-size+1,7800):
        interp.set_tensor(input['index'],samples[s:s+size].reshape(input['shape']))
        interp.invoke()
        score=interp.get_tensor(output['index']).reshape(-1)
        assert len(score)==len(labels)
        scores.append(float(score[foot]))
    return max(scores)
with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
    examples=list(pool.map(fetch,selection))
records=[]
for row,samples in examples:
    score=infer(samples)
    records.append((row['category'],row['filename'],int(row['fold']),score))
with open('scores.csv','w') as f:
    writer=csv.writer(f)
    writer.writerow(('category','filename','fold','max_footsteps_score'))
    writer.writerows(records)
print('size',len(records),'folds',sorted(set(r[2] for r in records)))
print('labels',len(labels),'input',size)
print('silence',infer(np.zeros(80000,np.float32)))
for t in [0.05,0.10,0.20,0.35,0.50,0.65]:
    p=[r for r in records if r[0]=='footsteps']; n=[r for r in records if r[0]!='footsteps']
    positives=sum(r[3]>=t for r in p); false=sum(r[3]>=t for r in n)
    print(f'{t:.2f} footsteps={positives}/{len(p)} false={false}/{len(n)}',[(g,sum(r[0]==g and r[3]>=t for r in n)) for g in groups[1:]])
positive_examples=[(r,a) for r,a in examples if r['category']=='footsteps']
background_examples=[(r,a) for r,a in examples if r['category'] in ('rain','clapping','door_wood_knock','breathing')]
def rms(a):
    return float(np.sqrt(np.mean(a*a)))
for decibel in (0,-6,-12):
    mixed=[]
    for j, (r,a) in enumerate(positive_examples):
        b=background_examples[(j*7)%len(background_examples)][1]
        n=min(len(a),len(b))
        x=a[:n] * (0.08/max(rms(a[:n]),1e-8))
        y=b[:n] * ((0.08*10**(-decibel/20))/max(rms(b[:n]),1e-8))
        wave=x+y
        wave=(wave / max(1,float(np.max(np.abs(wave))))).astype(np.float32)
        mixed.append(infer(wave))
    print('mixed',decibel,[(t, sum(s>=t for s in mixed),len(mixed)) for t in (0.05,0.1,0.2,0.35,0.5)])
