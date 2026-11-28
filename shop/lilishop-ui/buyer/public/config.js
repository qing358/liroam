// 部署地址不写在这里：本机由 scripts/dev.mjs 生成 config.local.js 覆盖，生产由 scripts/ui-config.mjs 按部署变量重写本文件
var BASE = {
  /**
   * @description api请求基础路径
   */
  API_DEV: {
    buyer: "http://127.0.0.1:8888",
  },
  API_PROD: {
    buyer: "",
  },
};
