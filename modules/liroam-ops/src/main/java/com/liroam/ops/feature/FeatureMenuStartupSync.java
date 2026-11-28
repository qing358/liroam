package com.liroam.ops.feature;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;

/**
 * manager-api 启动完成后按开关状态同步一次菜单停放：种子新关的功能、{@code R__liroam_menu} 重放写回的已停放行、上游 update-sql 新增的菜单都在此收口。
 * 失败只记日志，不阻止启动（菜单可在「功能开关」页重切一次修复）。
 */
public class FeatureMenuStartupSync implements ApplicationListener<ApplicationReadyEvent> {

    private static final Logger log = LoggerFactory.getLogger(FeatureMenuStartupSync.class);

    private final ShellFeatures features;

    public FeatureMenuStartupSync(ShellFeatures features) {
        this.features = features;
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        try {
            log.info("功能开关菜单停放已同步：{}", features.sync());
        } catch (RuntimeException e) {
            log.error("功能开关菜单停放同步失败", e);
        }
    }
}
