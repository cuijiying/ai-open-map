package com.aomap.geo.share;

/** 分享令牌缺失、被改过或已过期。这和「瓦片里没有要素」不是一回事。 */
public class ShareAccessException extends RuntimeException {

    public ShareAccessException(String message) {
        super(message);
    }
}
