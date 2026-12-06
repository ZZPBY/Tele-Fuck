package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

/**
 * JVM test fake: only the members used by TeleFuckModule.
 */
public class UserConfig {

    private static final UserConfig[] INSTANCES = new UserConfig[4];

    static {
        for (int i = 0; i < INSTANCES.length; i++) {
            INSTANCES[i] = new UserConfig();
        }
    }

    public long clientUserId;
    public int premiumNotifications;

    private TLRPC.User currentUser;

    public static UserConfig getInstance(int account) {
        return INSTANCES[account];
    }

    public TLRPC.User getCurrentUser() {
        return currentUser;
    }

    public void setCurrentUser(TLRPC.User user) {
        TLRPC.User previous = currentUser;
        currentUser = user;
        clientUserId = user.id;
        checkPremiumSelf(previous, user);
    }

    private void checkPremiumSelf(TLRPC.User oldUser, TLRPC.User newUser) {
        premiumNotifications++;
    }

    public boolean isPremium() {
        TLRPC.User user = currentUser;
        return user != null && user.premium;
    }
}
