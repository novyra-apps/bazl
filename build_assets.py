import json, os, urllib.request
from PIL import Image
from io import BytesIO
UA={"User-Agent":"InstinctJigsawAssetBot/1.0"}
C=json.load(open('/workspace/jigsaw/android/candidates2.json'))
OUT='/workspace/jigsaw/android/app/src/main/assets/photos'
os.makedirs(OUT,exist_ok=True)
base=json.load(open('/workspace/jigsaw/game/credits.json'))
have={b['key'] for b in base}
# how many to add per source category
plan=[("flower",2,"أزهار"),("city",2,"مدن"),("ruins",2,"آثار"),("animal",2,"حيوانات"),
      ("coast",1,"بحر"),("night",1,"سماء"),("desert",2,"طبيعة"),("alley",1,"آثار"),("cat",1,"حيوانات")]
used=set(b['file'] for b in base)
titles={
 "flower":["زهور الربيع","حقل مزهر"],"city":["أضواء المدينة","ليل المدينة"],"ruins":["أطلال قديمة","أعمدة الأثر"],
 "animal":["حياة برية","حيوان في البرية"],"coast":["موج وشاطئ"],"night":["نجوم الليل"],
 "desert":["كثبان رملية","صحراء وقت الغروب"],"alley":["زقاق حجري"],"cat":["قطة هادئة"]}
out=list(base)
idx={}
for cat,n,ar in plan:
    picked=0
    for it in C.get(cat,[]):
        if picked>=n: break
        if it['file'] if 'file' in it else it['title'] in used: continue
        if it['title'] in used: continue
        k=cat
        idx[k]=idx.get(k,0)+1
        key=f"{cat}{idx[k]}"
        try:
            raw=urllib.request.urlopen(urllib.request.Request(it['thumb'],headers=UA),timeout=60).read()
            im=Image.open(BytesIO(raw)).convert('RGB')
        except Exception as e:
            print('skip',it['title'],e); continue
        w,h=im.size; tw,th=3,4
        if w/h > tw/th:
            nw=int(h*tw/th); im=im.crop(((w-nw)//2,0,(w-nw)//2+nw,h))
        else:
            nh=int(w*th/tw); im=im.crop((0,(h-nh)//2,w,(h-nh)//2+nh))
        im=im.resize((900,1200),Image.LANCZOS)
        im.save(f"{OUT}/{key}-c.jpg",quality=86,optimize=True)
        used.add(it['title'])
        out.append(dict(key=key,title_ar=titles[cat][min(picked,len(titles[cat])-1)],cat=ar,
                        license=it['lic'],source=it['page'],file=it['title'],artist=it['artist']))
        picked+=1
        print('added',key,it['title'][:60],it['lic'])
json.dump(out,open('/workspace/jigsaw/android/app/src/main/assets/credits.json','w'),ensure_ascii=False,indent=1)
print('total',len(out))
