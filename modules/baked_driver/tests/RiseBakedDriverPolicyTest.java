package io.github.iamwilmar.mhriseport;

public final class RiseBakedDriverPolicyTest {
    public static void main(String[] args) {
        if (!RiseBakedDriverModule.autoSelect(true, false, false, false, false)) throw new AssertionError("fresh install selects bundled driver");
        if (RiseBakedDriverModule.autoSelect(false, false, false, false, false)) throw new AssertionError("only first deployment");
        if (RiseBakedDriverModule.autoSelect(true, true, false, false, false)) throw new AssertionError("explicit system selection preserved");
        if (RiseBakedDriverModule.autoSelect(true, false, true, false, false)) throw new AssertionError("legacy layout preserved");
        if (RiseBakedDriverModule.autoSelect(true, false, false, true, false)) throw new AssertionError("chosen driver preserved");
        if (RiseBakedDriverModule.autoSelect(true, false, false, false, true)) throw new AssertionError("installed driver history preserved");
        System.out.println("Bundled driver selection policy: OK");
    }
}
