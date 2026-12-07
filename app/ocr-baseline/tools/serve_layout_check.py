"""Serve a local check of the layout graphs using the application's exact WASM runtime."""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
PAGE = '''<!doctype html><meta charset="utf-8"><title>OCR layout runtime check</title>
<h1>OCR layout runtime check</h1><pre id="status">Loading runtime…</pre>
<script src="/runtime/tflite_web_api_cc_simd.js"></script><script>
const status = document.getElementById('status');
function setShapes(buffer, arrays) {
  const v=new DataView(buffer), indirect=p=>p+v.getUint32(p,true);
  function field(t,i){const vt=t-v.getInt32(t,true),s=4+i*2;if(s>=v.getUint16(vt,true))return 0;const o=v.getUint16(vt+s,true);return o?t+o:0;}
  const model=indirect(0),sg=indirect(indirect(field(model,2))+4);
  const tensors=indirect(field(sg,0)),inputs=indirect(field(sg,1));
  arrays.forEach((a,i)=>{const idx=v.getInt32(inputs+4+i*4,true),t=indirect(tensors+4+idx*4),shape=indirect(field(t,0));
    if(v.getUint32(shape,true)!==1)throw Error('Expected rank-one graph input');v.setInt32(shape+4,a.length,true);});
}
async function main(){
  const wasm=await (await fetch('/runtime/tflite_web_api_cc_simd.wasm')).arrayBuffer();
  const logs=[];
  const M=await tflite_web_api_ModuleFactory({wasmBinary:wasm,print:s=>logs.push(s),printErr:s=>logs.push(s)});
  const cases=await (await fetch('/cases')).json(),results=[];
  for(const name of cases){let ptr=null,runner=null;
    try{const f=await (await fetch('/models/'+name)).json();
      const buffer=await (await fetch('/models/'+f.stage+'.tflite')).arrayBuffer();setShapes(buffer,f.inputs);
      ptr=M._malloc(buffer.byteLength);M.HEAPU8.set(new Uint8Array(buffer),ptr);
      const made=M.TFLiteWebModelRunner.CreateFromBufferAndOptions(ptr,buffer.byteLength,{numThreads:1,enableProfiling:false,maxProfilingBufferEntries:1024});
      if(!made.ok())throw Error(made.errorMessage());runner=made.value();
      const inputs=runner.GetInputs();
      for(let i=0;i<inputs.size();i++){const data=inputs.get(i).data();
        data.set(data instanceof BigInt64Array ? f.inputs[i].map(BigInt):f.inputs[i]);}
      inputs.delete();if(!runner.Infer())throw Error('Infer failed');
      const outputs=runner.GetOutputs(),actual=Array.from(outputs.get(0).data(),Number);outputs.delete();
      const matching=actual.filter((x,i)=>x===f.expected[i]).length;
      results.push({name,stage:f.stage,labels:actual.length,matching,ok:actual.length===f.expected.length&&matching===actual.length});
    }catch(e){results.push({name,error:String(e),logs:logs.slice(-8),ok:false});}
    finally{if(runner)runner.delete();if(ptr!==null)M._free(ptr);}
    status.textContent=JSON.stringify(results,null,2);
  }
  await fetch('/result',{method:'POST',body:JSON.stringify(results)});
  status.textContent=(results.every(r=>r.ok)?'PASS ':'FAILED ')+results.length+' fixtures\\n'+JSON.stringify(results,null,2);
}
main().catch(async e=>{status.textContent='FAILED '+e;await fetch('/result',{method:'POST',body:JSON.stringify({error:String(e)})});});
</script>'''


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--models', type=Path, default=ROOT/'data/layout-models')
    ap.add_argument('--out', type=Path, required=True)
    ap.add_argument('--port', type=int, default=8878)
    args = ap.parse_args()
    runtime = ROOT.parent/'recognition/web-runtime'

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args): pass
        def send(self, data, mime):
            self.send_response(200); self.send_header('Content-Type', mime)
            self.send_header('Cache-Control', 'no-store'); self.send_header('Content-Length', str(len(data)))
            self.end_headers(); self.wfile.write(data)
        def do_GET(self):
            path = urlparse(self.path).path
            if path == '/': return self.send(PAGE.encode(), 'text/html; charset=utf-8')
            if path == '/cases': return self.send(json.dumps(sorted(p.name for p in args.models.glob('trace-*.json'))).encode(), 'application/json')
            if path.startswith('/runtime/'): base, name = runtime, path.removeprefix('/runtime/')
            elif path.startswith('/models/'): base, name = args.models, path.removeprefix('/models/')
            else: self.send_error(404); return
            if '/' in name or not (base/name).is_file(): self.send_error(404); return
            mime = 'text/javascript' if name.endswith('.js') else ('application/wasm' if name.endswith('.wasm') else 'application/octet-stream')
            self.send((base/name).read_bytes(), mime)
        def do_POST(self):
            if self.path != '/result': self.send_error(404); return
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size < 1000000: self.send_error(400); return
            result = json.loads(self.rfile.read(size))
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_text(json.dumps(result, indent=2)+'\n')
            print(json.dumps(result), flush=True)
            self.send(b'{}', 'application/json')
    print(f'http://127.0.0.1:{args.port}/', flush=True)
    ThreadingHTTPServer(('127.0.0.1', args.port), Handler).serve_forever()


if __name__ == '__main__': main()
