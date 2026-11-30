package com.liroam.shell.mp;

/**
 * 微信小程序服务端网关抽象：隔离微信 HTTP 协议细节，便于契约桩测试与凭证替换。
 */
public interface WechatMpGateway {

    /**
     * {@code jscode2session} 换取的小程序身份标识（{@code session_key} 不出网关、不下发前端）。
     */
    record CodeSession(String openId, String unionId) {
    }

    CodeSession code2Session(String loginCode);

    String resolvePhoneNumber(String phoneCode);
}
