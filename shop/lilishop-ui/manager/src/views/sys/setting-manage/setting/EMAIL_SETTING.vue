<template>
  <div class="setting-page">
    <el-form ref="formValidateRef" label-width="180px" label-position="right" :model="formValidate" :rules="ruleValidate">
      <div class="setting-section">
        <div class="section-title">基础设置</div>
        <el-form-item label="是否测试模式" prop="isTestModel">
          <div class="field-item">
            <el-radio-group v-model="formValidate.isTestModel">
              <el-radio-button value="true">开启</el-radio-button>
              <el-radio-button value="false">关闭</el-radio-button>
            </el-radio-group>
            <span class="field-desc">测试模式则不实际发送邮件，邮箱验证码固定为：111111</span>
          </div>
        </el-form-item>
        <el-form-item label="发件人显示名称" prop="fromName">
          <div class="field-item">
            <el-input v-model="formValidate.fromName" placeholder="例如：轻游 Liroam" />
            <span class="field-desc">买家收到验证码与 eSIM 交码二维码邮件时显示的发件人名称</span>
          </div>
        </el-form-item>
      </div>

      <div class="setting-section">
        <div class="section-title">SMTP 服务器配置</div>
        <el-form-item label="SMTP 服务器地址" prop="host">
          <div class="field-item">
            <el-input v-model="formValidate.host" placeholder="例如：smtp.qq.com" />
            <span class="field-desc">腾讯企业邮或 QQ 邮箱填写 smtp.qq.com</span>
          </div>
        </el-form-item>
        <el-form-item label="SMTP 端口" prop="port">
          <div class="field-item">
            <el-input v-model="formValidate.port" placeholder="465" />
            <span class="field-desc">SSL 加密端口默认 465</span>
          </div>
        </el-form-item>
        <el-form-item label="启用 SSL 加密" prop="sslEnable">
          <div class="field-item">
            <el-radio-group v-model="formValidate.sslEnable">
              <el-radio-button value="true">开启</el-radio-button>
              <el-radio-button value="false">关闭</el-radio-button>
            </el-radio-group>
            <span class="field-desc">使用 465 端口时请保持开启 SSL</span>
          </div>
        </el-form-item>
        <el-form-item label="发件人邮箱账号" prop="username">
          <div class="field-item">
            <el-input v-model="formValidate.username" placeholder="例如：service@mymanyou.com 或 374149212@qq.com" />
          </div>
        </el-form-item>
        <el-form-item label="邮箱 SMTP 授权码" prop="password">
          <div class="field-item">
            <el-input v-model="formValidate.password" type="password" show-password placeholder="请输入 SMTP 授权码" />
            <span class="field-desc">QQ 邮箱请在设置 &gt; 账户 &gt; POP3/IMAP/SMTP服务中生成 16 位授权码</span>
          </div>
        </el-form-item>
      </div>

      <div class="submit-bar">
        <el-button type="primary" @click="submit('formValidateRef')">保存</el-button>
      </div>
    </el-form>
  </div>
</template>
<script setup>
import { getCurrentInstance, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { setSetting } from "@/api/index";
import { handleSubmit } from "./validate";

const props = defineProps(["res", "type"]);
const { proxy } = getCurrentInstance();

const formValidateRef = ref(null);
const formValidate = ref({
  host: "smtp.qq.com",
  port: "465",
  username: "",
  password: "",
  fromName: "轻游 Liroam",
  sslEnable: "true",
  isTestModel: "false",
});

const ruleValidate = reactive({
  host: [{ required: true, message: "请填写 SMTP 服务器地址", trigger: "blur" }],
  port: [{ required: true, message: "请填写 SMTP 端口", trigger: "blur" }],
  username: [{ required: true, message: "请填写发件人邮箱账号", trigger: "blur" }],
  password: [{ required: true, message: "请填写邮箱 SMTP 授权码", trigger: "blur" }],
  fromName: [{ required: true, message: "请填写发件人显示名称", trigger: "blur" }],
});

function submit(name) {
  handleSubmit(proxy, name)
    .then(() => {
      setupSetting();
    })
    .catch(() => {});
}

function setupSetting() {
  const payload = {
    host: (formValidate.value.host || "").trim(),
    port: Number(formValidate.value.port) || 465,
    username: (formValidate.value.username || "").trim(),
    password: (formValidate.value.password || "").trim(),
    fromName: (formValidate.value.fromName || "轻游 Liroam").trim(),
    sslEnable: String(formValidate.value.sslEnable) === "true",
    isTestModel: String(formValidate.value.isTestModel) === "true",
  };
  setSetting(props.type, payload).then((res) => {
    if (res.success) {
      ElMessage.success("保存成功!");
    } else {
      ElMessage.error("保存失败!");
    }
  });
}

function init() {
  const parsed = props.res ? JSON.parse(props.res) : {};
  formValidate.value = {
    host: parsed.host != null && parsed.host !== "" ? String(parsed.host) : "smtp.qq.com",
    port: parsed.port != null && parsed.port !== "" ? String(parsed.port) : "465",
    username: parsed.username != null ? String(parsed.username).replace(/&#64;/g, "@") : "",
    password: parsed.password != null ? String(parsed.password) : "",
    fromName: parsed.fromName != null && parsed.fromName !== "" ? String(parsed.fromName) : "轻游 Liroam",
    sslEnable: parsed.sslEnable != null ? String(parsed.sslEnable) : "true",
    isTestModel: parsed.isTestModel != null ? String(parsed.isTestModel) : "false",
  };
}

init();
</script>

<style lang="scss" scoped>
@import "./style.scss";

.setting-page {
  padding: 16px 0;
}

.setting-section {
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter, #ebeef5);
  border-radius: 4px;
  padding: 20px 24px 4px;
  margin-bottom: 16px;
}

.section-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary, #303133);
  margin-bottom: 20px;
}

.field-item {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.field-desc {
  margin-top: 8px;
  color: var(--el-text-color-secondary, #999);
  font-size: 12px;
  line-height: 1.4;
}

:deep(.el-input) {
  width: 400px !important;
}

.submit-bar {
  text-align: center;
  margin: 24px 0 8px;
}
</style>
