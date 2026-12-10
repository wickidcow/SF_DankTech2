package io.github.sefiraat.danktech2.diagnostics;

/** Pure conservation check for an offer to a previously empty output slot. */
final class DankUnloadQuantity {
    private DankUnloadQuantity() {}

    static int offer(int reserve, int stackLimit) {
        if (reserve < 1 || stackLimit < 1) throw new IllegalArgumentException("Invalid reserve or limit");
        return Math.min(reserve - 1, stackLimit);
    }

    static int accepted(int reserve, int stackLimit, int observed, int remainder) {
        int offered = offer(reserve, stackLimit);
        if (observed < 0 || remainder < 0 || observed > offered || remainder != offered - observed) {
            throw new IllegalArgumentException("Output/remainder do not conserve offer");
        }
        return observed;
    }
}
