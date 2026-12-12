package com.example.auth.web;

import cloud.tianai.captcha.resource.CrudResourceStore;
import cloud.tianai.captcha.resource.ResourceStore;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * tianai 的 init-default-resource 只注册滑块模板与字体，背景图需单独注册。
 * 没有任何 SLIDER 背景资源时补一张内置背景，业务注册后不会被覆盖。
 */
@Slf4j
public class AuthCaptchaResourceInitializer {

    private static final String SLIDER = "SLIDER";
    private static final String DEFAULT_TAG = "default";
    private static final String DEFAULT_BACKGROUND = "META-INF/cut-image/resource/1.jpg";
    private static final String RESOURCE_TYPE = "classpath";

    public AuthCaptchaResourceInitializer(ResourceStore resourceStore) {
        if (!(resourceStore instanceof CrudResourceStore crudResourceStore)) {
            return;
        }
        if (!crudResourceStore.listResourcesByTypeAndTag(SLIDER, null).isEmpty()
                || !crudResourceStore.listResourcesByTypeAndTag(SLIDER, DEFAULT_TAG).isEmpty()) {
            return;
        }
        crudResourceStore.addResource(SLIDER, new Resource(RESOURCE_TYPE, DEFAULT_BACKGROUND));
        crudResourceStore.addResource(SLIDER, new Resource(RESOURCE_TYPE, DEFAULT_BACKGROUND, DEFAULT_TAG));
        log.info("未发现滑块背景资源，已注册内置背景 {}", DEFAULT_BACKGROUND);
    }
}
