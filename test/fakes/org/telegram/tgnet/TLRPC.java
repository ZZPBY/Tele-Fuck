package org.telegram.tgnet;

/**
 * JVM test fake of the TLRPC.User hierarchy.
 * In the real app TLRPC.User is abstract with public long id / boolean premium / boolean self.
 */
public final class TLRPC {

    private TLRPC() {
    }

    public static abstract class User {
        public long id;
        public boolean premium;
        public boolean self;
    }

    public static class TL_user extends User {
    }
}
