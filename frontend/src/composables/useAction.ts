import { ref } from "vue";
import { ElMessage } from "element-plus";
import { errorMessage } from "../api";
export function useAction() {
  const busy = ref(false),
    actionError = ref("");
  async function execute(work: () => Promise<void>, success = "操作已完成。") {
    if (busy.value) return false;
    busy.value = true;
    actionError.value = "";
    try {
      await work();
      if (success) ElMessage.success(success);
      return true;
    } catch (error) {
      actionError.value = errorMessage(error);
      return false;
    } finally {
      busy.value = false;
    }
  }
  return { busy, actionError, execute };
}
