# -*- coding: utf-8 -*-
import io, json

base = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\resources\assets\lupai\lang'

for fn, block, item, item2, tip1, tip2 in [
    ('zh_cn.json',
     '自定义图片牌（大）', '自定义图片牌（大）', '路牌扳手',
     '海报牌：右击下一张 / 潜行右击上一张',
     '图片放在 config/lupai/posters/'),
    ('en_us.json',
     'Custom Poster Sign', 'Custom Poster Sign', 'Sign Wrench',
     'Poster sign: right-click for next image / sneak-click for previous',
     'Put images in config/lupai/posters/'),
]:
    p = base + '\\' + fn
    d = json.loads(io.open(p, encoding='utf-8').read())
    d['block.lupai.sign_poster'] = block
    d['item.lupai.sign_poster'] = item
    d.setdefault('item.lupai.sign_wrench', item2)
    d['tooltip.lupai.sign_poster.use'] = tip1
    d['tooltip.lupai.sign_poster.path'] = tip2
    io.open(p, 'w', encoding='utf-8').write(json.dumps(d, ensure_ascii=False, indent=2) + '\n')
    print(fn, 'ok')
