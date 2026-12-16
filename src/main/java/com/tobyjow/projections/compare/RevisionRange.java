package com.tobyjow.projections.compare;

public record RevisionRange(String before, String after) {
    public static final String WORKING_TREE = "working-tree";

    public RevisionRange {
        validate(before);
        validate(after);
    }

    private static void validate(String revision) {
        if (!revision.matches("[A-Za-z0-9_@./^~{}+:-]+") || revision.startsWith("-") || revision.contains("..")) {
            throw new IllegalArgumentException("Enter a commit, branch or tag in each revision field.");
        }
    }

    boolean includesWorkingTree() { return WORKING_TREE.equals(after); }
}
