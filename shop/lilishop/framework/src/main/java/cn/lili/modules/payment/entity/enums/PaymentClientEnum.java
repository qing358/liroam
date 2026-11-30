package cn.lili.modules.payment.entity.enums;

/**
 * 支付方式枚举
 *
 * @author Chopper
 * @since 2020/12/18 18:08
 */
public enum PaymentClientEnum {

    /**
     * app支付
     **/
    APP,
    /**
     * 展示二维码扫描支付
     */
    NATIVE,
    /**
     * 公众号内部调用支付
     */
    JSAPI,
    /**
     * 普通移动网页调用支付app
     */
    H5,
    /**
     *  小程序，通常指微信小程序
     */
    MP,
    /**
     * 电脑网站支付：跳转支付渠道的网页收银台
     */
    PC,
    /**
     * 微信内网页环境
     */
    WECHAT_H5,
    /**
     * 微信小程序终端（与客户端枚举对齐）
     */
    WECHAT_MP
}
