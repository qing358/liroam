package com.liroam.payment.adapter.lakala;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "liroam.lakala")
public class LakalaProperties {

    private String baseUrl = "https://s2.lakala.com";
    private String appId;
    private String serialNo;
    private String merchantNo;
    private String termNo;
    private String subAppId;
    private String privateKeyPath;
    private List<String> certPaths = new ArrayList<>();
    private String notifyUrl;
    private String callbackUrl;
    private String embeddedMpAppId = "wx889424d565967811";
    private String refundPath = "/api/v3/labs/relation/refund";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getSerialNo() {
        return serialNo;
    }

    public void setSerialNo(String serialNo) {
        this.serialNo = serialNo;
    }

    public String getMerchantNo() {
        return merchantNo;
    }

    public void setMerchantNo(String merchantNo) {
        this.merchantNo = merchantNo;
    }

    public String getTermNo() {
        return termNo;
    }

    public void setTermNo(String termNo) {
        this.termNo = termNo;
    }

    public String getSubAppId() {
        return subAppId;
    }

    public void setSubAppId(String subAppId) {
        this.subAppId = subAppId;
    }

    public String getPrivateKeyPath() {
        return privateKeyPath;
    }

    public void setPrivateKeyPath(String privateKeyPath) {
        this.privateKeyPath = privateKeyPath;
    }

    public List<String> getCertPaths() {
        return certPaths;
    }

    public void setCertPaths(List<String> certPaths) {
        this.certPaths = certPaths == null ? new ArrayList<>() : new ArrayList<>(certPaths);
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public void setNotifyUrl(String notifyUrl) {
        this.notifyUrl = notifyUrl;
    }

    public String getCallbackUrl() {
        return callbackUrl;
    }

    public void setCallbackUrl(String callbackUrl) {
        this.callbackUrl = callbackUrl;
    }

    public String getEmbeddedMpAppId() {
        return embeddedMpAppId;
    }

    public void setEmbeddedMpAppId(String embeddedMpAppId) {
        this.embeddedMpAppId = embeddedMpAppId;
    }

    public String getRefundPath() {
        return refundPath;
    }

    public void setRefundPath(String refundPath) {
        this.refundPath = refundPath;
    }
}
