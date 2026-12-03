import glob, xml.etree.ElementTree as ET
t=f=e=s=0; n=0
for p in glob.glob(r'O:/dev/enroute-android/app/build/test-results/testDebugUnitTest/*.xml'):
    r=ET.parse(p).getroot(); n+=1
    t+=int(r.get('tests',0)); f+=int(r.get('failures',0)); e+=int(r.get('errors',0)); s+=int(r.get('skipped',0))
print(f"TOTAL {t} fail {f} err {e} skip {s} suites {n}")
