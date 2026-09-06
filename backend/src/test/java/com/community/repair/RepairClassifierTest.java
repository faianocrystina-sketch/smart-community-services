package com.community.repair;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class RepairClassifierTest {
    private final RepairClassifier classifier=new RepairClassifier();
    @Test void uniqueCategoryCountsDistinctKeywords(){
        var result=classifier.classify("厨房水管漏水，漏水已经两天");assertThat(result.category()).isEqualTo("PLUMBING");assertThat(result.confident()).isTrue();assertThat(result.reason()).contains("水管","漏水");
    }
    @Test void tiedOrUnknownCategoriesRequireManualDispatch(){
        assertThat(classifier.classify("水管和电梯都需要查看").confident()).isFalse();
        assertThat(classifier.classify("帮忙看看家中问题").confident()).isFalse();
    }
    @Test void otherIsAnExplicitCategory(){assertThat(classifier.classify("其他咨询问题").category()).isEqualTo("OTHER");}
}
