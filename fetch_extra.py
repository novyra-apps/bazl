import json, os, re, urllib.parse, urllib.request
from PIL import Image
API="https://commons.wikimedia.org/w/api.php"
UA={"User-Agent":"InstinctJigsawAssetBot/1.0"}
OK=("cc0","public domain","no restrictions","cc by")
def q(p):
    return json.load(urllib.request.urlopen(urllib.request.Request(API+"?"+urllib.parse.urlencode(p),headers=UA),timeout=40))
def search(term,limit=16):
    d=q({"action":"query","format":"json","generator":"search","gsrsearch":"filetype:bitmap "+term,
         "gsrnamespace":6,"gsrlimit":limit,"prop":"imageinfo","iiprop":"url|size|extmetadata","iiurlwidth":1600})
    out=[]
    for p in (d.get("query",{}).get("pages",{}) or {}).values():
        ii=(p.get("imageinfo") or [{}])[0]; meta=ii.get("extmetadata",{}) or {}
        lic=(meta.get("LicenseShortName",{}).get("value") or "").strip()
        art=re.sub("<[^>]+>","",meta.get("Artist",{}).get("value") or "").strip()
        if not any(k in lic.lower() for k in OK): continue
        w,h=ii.get("width",0),ii.get("height",0)
        if w<1200 or h<1200: continue
        out.append(dict(title=p["title"],w=w,h=h,lic=lic,artist=art[:120],page=ii.get("descriptionurl",""),
                        thumb=ii.get("thumburl") or ii.get("url")))
    return out
TOPICS={
 "mountain":"alpine mountain lake reflection",
 "flower":"flower field bloom meadow",
 "waterfall":"waterfall forest",
 "city":"city skyline night lights",
 "harbor":"harbor boats fishing port",
 "ruins":"ancient ruins temple columns",
 "animal":"wildlife elephant savanna",
 "bird":"bird portrait plumage",
}
cands=json.load(open('/workspace/jigsaw/game/candidates.json')) if os.path.exists('/workspace/jigsaw/game/candidates.json') else {}
for k,t in TOPICS.items():
    try:
        r=search(t); cands[k]=r; print(k,len(r))
    except Exception as e: print(k,'ERR',e)
json.dump(cands,open('/workspace/jigsaw/android/candidates2.json','w'),ensure_ascii=False,indent=1)
