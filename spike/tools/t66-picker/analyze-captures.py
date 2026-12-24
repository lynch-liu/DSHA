from PIL import Image
import collections
img = Image.open(r'C:LOCALDSHAepospikeevidenceT66-PICKERaw	66-screen2-20261224-184637.png').convert('RGB')
w,h = img.size
print('size', w, h)
small = img.resize((w//4, h//4))
cnt = collections.Counter(small.getdata())
print('unique colors (quarter):', len(cnt))
print('top5:', cnt.most_common(5))
# region below status text (y>450 full scale => y>112 quarter)
px = img.load()
dark = light = 0; tot = 0
for y in range(460, h, 20):
    for x in range(0, w, 20):
        r,g,b = px[x,y]; tot += 1
        if r<30 and g<30 and b<30: dark += 1
        elif r>200 and g>200 and b>200: light += 1
print('below-status sampled:', tot, 'dark:', dark, 'light:', light)