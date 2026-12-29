import xml.etree.ElementTree as ET, urllib.request as u,concurrent.futures as cf,os,zipfile,time
root="https://repo.maven.apache.org/maven2/"
google="https://dl.google.com/dl/android/maven2/"
def get(name,url):
 if os.path.isfile(name):return
 for i in range(2):
  try:
   r=u.urlopen(url,timeout=80);out=r.read()
   open(name,'wb').write(out);return
  except Exception as err:
   if i==1:print(name,err,flush=True)
def dep(d):
 g,a,v=d.split(':')
 p=a+'-'+v
 group=google if g.startswith('androidx') else root
 head=group+g.replace('.','/')+'/'+a+'/'+v+'/'+p
 ext='aar' if g in ('androidx.test','androidx.test.espresso','androidx.tracing') else 'jar'
 get('libs/'+p+'.'+ext,head+'.'+ext)
 if ext=='aar' and os.path.isfile('libs/'+p+'.aar'):
  open('libs/'+p+'.jar','wb').write(zipfile.ZipFile('libs/'+p+'.aar').read('classes.jar'))
 if g not in ['org.robolectric','com.google.guava','org.ow2.asm']:return []
 get(p+'.pom',head+'.pom')
 if not os.path.exists(p+'.pom'):return []
 et=ET.parse(p+'.pom')
 out=[]
 for e in et.findall('{*}dependencies/{*}dependency'):
  gg,aa,vv=[e.findtext('{*}'+k) or '' for k in ('groupId','artifactId','version')]
  if e.findtext('{*}scope') in ('test','provided') or not vv or '$' in vv:continue
  out.append(gg+':'+aa+':'+vv)
 return out
q={'org.robolectric:robolectric:4.14.1','junit:junit:4.13.2','org.hamcrest:hamcrest-core:1.3','com.google.guava:failureaccess:1.0.2'}
seen=set();os.makedirs('libs',exist_ok=True)
with cf.ThreadPoolExecutor(10) as pool:
 while q:
  print(q,flush=True);seen.update(q)
  q=set(sum(pool.map(dep,q),[]))-seen
for group,version in [('android-all','14-robolectric-10818077'), ('android-all-instrumented','14-robolectric-10818077-i7'),('android-all-instrumented','15-robolectric-12650502-i7')]:
 name=group+'-'+version+'.jar'
 get(name,root+'org/robolectric/'+group+'/'+version+'/'+name)
