package org.telegram.ui;

import android.view.View;

import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

/** 假 SettingsActivity：提供设置列表与入口行所需的原生 SettingCell.Factory。 */
public class SettingsActivity {

    public Object searchItem;

    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
    }

    public void onClick(UItem item, View view, int position, float x, float y) {
    }

    public static class SettingCell {

        public static class Factory {

            /** 假 Factory 的 viewType，用来确认入口行确实走了原生 SettingCell。 */
            public static final int VIEW_TYPE = 0x5E77;

            private static UItem of(int id, int iconColorTop, int iconColorBottom, int icon,
                                    CharSequence title, CharSequence subtitle, CharSequence value) {
                UItem item = new UItem(VIEW_TYPE);
                item.id = id;
                item.iconResId = icon;
                item.text = title;
                item.subtext = subtitle;
                item.textValue = value;
                return item;
            }

            public static UItem of(int id, int iconColorTop, int iconColorBottom, int icon,
                                   CharSequence title, CharSequence subtitle) {
                return of(id, iconColorTop, iconColorBottom, icon, title, subtitle, null);
            }

            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter,
                                 UniversalRecyclerView listView) {
            }
        }
    }
}
