# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\SignBlockEntity.java'
s = io.open(p, encoding='utf-8').read()

if 'manualEdit' not in s:
    # 字段
    old = '''    /** 大牌专用：完整版面参数（JSON） */
    private String layoutJson = "";'''
    new = '''    /** 大牌专用：完整版面参数（JSON） */
    private String layoutJson = "";
    /** 手动编辑开关：开启后牌面文字以 {@link #customText} 为准，不再随路网自动更新 */
    private boolean manualEdit = false;
    /** 手动编辑的文字：槽位名 → 中文字（英文行沿用自动内容） */
    private final java.util.Map<String, String> customText = new java.util.HashMap<>();'''
    assert old in s
    s = s.replace(old, new, 1)

    # 访问器（挂在 posterName 访问器后面）
    old2 = '''    public void setPosterName(String n) { this.posterName = n == null ? "" : n; setChanged(); }'''
    new2 = old2 + '''

    public boolean isManualEdit() { return manualEdit; }

    public void setManualEdit(boolean b) { this.manualEdit = b; setChanged(); }

    /** 只读视图：槽位名 → 文字 */
    public java.util.Map<String, String> getCustomText() { return customText; }

    public void setCustomText(String slot, String text) {
        if (slot == null || slot.isEmpty()) return;
        if (text == null || text.isEmpty()) customText.remove(slot);
        else customText.put(slot, text);
        setChanged();
    }

    public void clearCustomText() {
        customText.clear();
        setChanged();
    }'''
    assert old2 in s
    s = s.replace(old2, new2, 1)

    # NBT 写
    old3 = '''        tag.putString("PosterName", getPosterName());'''
    new3 = old3 + '''
        tag.putBoolean("ManualEdit", manualEdit);
        if (!customText.isEmpty()) {
            CompoundTag ct = new CompoundTag();
            for (java.util.Map.Entry<String, String> en : customText.entrySet()) {
                ct.putString(en.getKey(), en.getValue());
            }
            tag.put("CustomText", ct);
        }'''
    assert old3 in s
    s = s.replace(old3, new3, 1)

    # NBT 读
    old4 = '''        posterName = tag.contains("PosterName") ? tag.getString("PosterName") : "";'''
    new4 = old4 + '''
        manualEdit = tag.contains("ManualEdit") && tag.getBoolean("ManualEdit");
        customText.clear();
        if (tag.contains("CustomText")) {
            CompoundTag ct = tag.getCompound("CustomText");
            for (String k : ct.getAllKeys()) {
                customText.put(k, ct.getString(k));
            }
        }'''
    assert old4 in s
    s = s.replace(old4, new4, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('BE manualEdit ok:', 'manualEdit' in s, 'CustomText' in s)
