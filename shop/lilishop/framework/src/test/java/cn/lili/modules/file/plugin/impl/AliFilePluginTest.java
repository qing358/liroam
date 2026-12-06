package cn.lili.modules.file.plugin.impl;

import cn.lili.modules.system.entity.dto.OssSetting;
import com.aliyun.oss.common.comm.SignVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AliFilePluginTest {

    @Test
    void resolvesRegionFromPublicAndInternalEndpoints() {
        assertEquals("cn-qingdao", AliFilePlugin.resolveRegion("oss-cn-qingdao.aliyuncs.com"));
        assertEquals("cn-qingdao", AliFilePlugin.resolveRegion("oss-cn-qingdao-internal.aliyuncs.com"));
        assertEquals("cn-hangzhou", AliFilePlugin.resolveRegion("https://oss-cn-hangzhou-internal.aliyuncs.com"));
        assertEquals("cn-qingdao", AliFilePlugin.resolveRegion(""));
    }

    @Test
    void usesV4SignatureAndPublicUrlPrefixEvenWithInternalEndpoint() {
        OssSetting setting = new OssSetting();
        setting.setAliyunOSSBucketName("liroam");
        setting.setAliyunOSSEndPoint("oss-cn-qingdao-internal.aliyuncs.com");
        setting.setAliyunOSSAccessKeyId("ak");
        setting.setAliyunOSSAccessKeySecret("sk");

        AliFilePlugin plugin = new AliFilePlugin(setting);
        assertEquals(SignVersion.V4, plugin.buildClientConfiguration().getSignatureVersion());
        assertEquals("https://liroam.oss-cn-qingdao.aliyuncs.com/", plugin.getUrlPrefix());
    }
}
