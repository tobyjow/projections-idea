package com.tobyjow.projections;

record RevisionRange(String before, String after) {
    RevisionRange {
        validate(before);
        validate(after);
    }

    private static void validate(String revision) {
        if (!revision.matches("[A-Za-z0-9_@./^~{}+:-]+") || revision.startsWith("-") || revision.contains("..")) {
            throw new IllegalArgumentException("Enter a commit, branch or tag in each revision field.");
        }
    }

    boolean includesWorkingTree() { return GitSources.WORKING_TREE.equals(after); }
}
