package com.tinride.push;

/** Delivers a push to one phone. Firebase in the app; a fake in tests. */
public interface PushSender {

    enum Result { SENT, TOKEN_GONE, FAILED, OFF }

    Result send(String token, PushMessage message);
}
