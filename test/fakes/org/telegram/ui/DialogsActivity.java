package org.telegram.ui;

/**
 * JVM test fake: mirrors the one anchor the module hooks in the real DialogsActivity
 * (the tab long-press menu asks this for the default filter before adding "Show Unread").
 */
public class DialogsActivity {

    public Object findDefaultDialogFilter() {
        return "default-filter";
    }
}
