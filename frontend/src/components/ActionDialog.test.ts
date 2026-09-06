import { mount, flushPromises } from "@vue/test-utils";
import { describe, it, expect } from "vitest";
import ElementPlus from "element-plus";
import ActionDialog from "./ActionDialog.vue";
describe("办理确认弹窗", () => {
  it("提交中禁用关闭入口与重复确认，失败后保留明确错误", async () => {
    const wrapper = mount(ActionDialog, {
      props: { modelValue: true, title: "确认提交", busy: true, error: "" },
      global: { plugins: [ElementPlus], stubs: { Teleport: true } },
    });
    await flushPromises();
    const dialog = wrapper.findComponent({ name: "ElDialog" });
    expect(dialog.props("closeOnClickModal")).toBe(false);
    expect(dialog.props("closeOnPressEscape")).toBe(false);
    expect(dialog.props("showClose")).toBe(false);
    await wrapper.setProps({
      busy: false,
      error: "名额刚被其他居民占用，请重新选择。",
    });
    await flushPromises();
    expect(wrapper.text()).toContain("名额刚被其他居民占用");
    expect(dialog.props("showClose")).toBe(true);
    wrapper.unmount();
  });
});
