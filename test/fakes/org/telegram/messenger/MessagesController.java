package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

import java.util.HashMap;

/**
 * JVM test fake: mirrors the real signatures that TeleFuckModule hooks.
 */
public class MessagesController extends BaseController {

    public final HashMap<Long, TLRPC.User> users = new HashMap<>();

    public MessagesController(int account) {
        super(account);
    }

    /** Real Telegram returns config.premiumLocked && !isPremium(); fake says "blocked". */
    public boolean premiumFeaturesBlocked() {
        return true;
    }

    /** Real Telegram reads UserFull.sponsored_enabled; fake says "ads enabled". */
    public boolean isSponsoredDisabled() {
        return false;
    }

    /** Real Telegram reads the news_feed app config (default "premium"); fake says "allowed". */
    public boolean newsFeedAllowed() {
        return true;
    }

    public boolean putUser(TLRPC.User user, boolean fromCache) {
        return putUser(user, fromCache, false);
    }

    public boolean putUser(TLRPC.User user, boolean fromCache, boolean force) {
        users.put(user.id, user);
        if (user.id == UserConfig.getInstance(currentAccount).clientUserId) {
            UserConfig.getInstance(currentAccount).setCurrentUser(user);
        }
        return true;
    }
}
