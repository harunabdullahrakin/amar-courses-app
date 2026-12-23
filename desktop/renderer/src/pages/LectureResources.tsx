import { useEffect, useRef, useState } from 'react';
import type { LectureResources as Resources } from '../../../electron/types';
import { getBridge } from '../bridge';

const approved = (value: string) => /^https:\/\/(?:docs|drive)\.google\.com\/(?:[\w-]+\/d\/[\w-]+\/preview|embeddedfolderview)(?:\?|$)/.test(value);

export function LectureResources({lessonId,linkedVideo=false}:{lessonId:number;linkedVideo?:boolean}) {
  const [resources,setResources]=useState<Resources>();
  const [preview,setPreview]=useState<{url:string;title:string}>();
  const [error,setError]=useState('');
  const generation=useRef(0);
  const local=useRef<string>();
  const release=()=>{
    if(local.current) URL.revokeObjectURL(local.current);
    local.current=undefined;
  };
  useEffect(()=>{
    let active=true;
    setResources(undefined);setPreview(undefined);setError('');
    getBridge().getLectureResources(lessonId).then(result=>{if(active)setResources(result);}).catch(()=>{});
    return ()=>{active=false;generation.current++;release();};
  },[lessonId]);
  const documents=(resources?.documents||[]).filter(row=>row.mime_type==='application/pdf');
  const drive=(resources?.drive_previews||[]).filter(approved);
  const showVideo = linkedVideo && resources?.youtube_available;
  if (!documents.length && !drive.length && !showVideo) return null;
  return <section className="card" aria-label="Lecture sheets and resources">
    <h3>Lecture sheets and resources</h3>
    <div style={{display:'flex',gap:8,flexWrap:'wrap'}}>
      {documents.map(doc=><button key={doc.id} className="btn btn-outline" onClick={async()=>{
        const n=++generation.current;
        release();setPreview(undefined);setError('');
        try{
          const data=await getBridge().readLecturePdf(lessonId,doc.id);
          if(n!==generation.current)return;
          local.current=URL.createObjectURL(new Blob([data],{type:'application/pdf'}));
          setPreview({url:local.current,title:doc.title});
        }catch{if(n===generation.current)setError('Could not open this lecture sheet.');}
      }}>{doc.title}</button>)}
      {drive.map((url,i)=><button key={url} className="btn btn-outline" onClick={()=>{
        generation.current++;release();setError('');setPreview({url,title:'Drive resource '+(i+1)});
      }}>Read Drive resource {i+1}</button>)}
      {showVideo&&<button className="btn btn-outline" onClick={async()=>{
        const n=++generation.current;
        release();setPreview(undefined);setError('');
        try{
          const url=await getBridge().getYouTubeEmbed(lessonId);
          if(!url||!/^http:\/\/127\.0\.0\.1:\d+\//.test(url))throw new Error('Linked video unavailable');
          if(n===generation.current)setPreview({url,title:'Linked lesson video'});
        }catch{if(n===generation.current)setError('Could not open this linked video.');}
      }}>Play linked video</button>}
    </div>
    {error&&<p role="alert">{error}</p>}
    {preview&&<div style={{display:'grid',gap:8,marginTop:12}}>
      <button className="btn btn-outline" onClick={()=>{generation.current++;release();setPreview(undefined);}}>Close preview</button>
      <iframe title={preview.title} src={preview.url} referrerPolicy="no-referrer"
        style={{width:'100%',height:'min(68vh,680px)',background:'white',border:0}}/>
    </div>}
  </section>;
}
