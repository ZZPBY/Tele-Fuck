package org.telegram.ui.Components;

/** 假 UItem：只保留设置入口行会用到的字段和工厂方法。 */
public class UItem {

    public int id;
    public int iconResId;
    public int viewType;
    public CharSequence text;
    public CharSequence subtext;
    public CharSequence textValue;

    public UItem() {
    }

    public UItem(int viewType) {
        this.viewType = viewType;
    }

    public static UItem asSettingsCell(int id, CharSequence text, CharSequence value) {
        UItem item = new UItem(101);
        item.id = id;
        item.text = text;
        item.subtext = value;
        return item;
    }
}
