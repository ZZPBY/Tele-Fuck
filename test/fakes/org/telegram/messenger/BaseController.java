package org.telegram.messenger;

public class BaseController {

    protected final int currentAccount;

    public BaseController(int account) {
        this.currentAccount = account;
    }
}
