import os
root = r'O:/dev/enroute-android/app/src/main/java'
n = t = 0
for r, d, f in os.walk(root):
    for x in f:
        if x.endswith('.kt'):
            n += 1
            t += sum(1 for _ in open(os.path.join(r, x), encoding='utf-8', errors='replace'))
print('files', n, 'lines', t)
