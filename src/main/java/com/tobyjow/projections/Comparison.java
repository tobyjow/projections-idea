package com.tobyjow.projections;

record Comparison(Target target, RevisionRange range, boolean trusted) {
    enum Engine { JAVA, MAVEN, CLI }

    record Target(String id, Engine engine, boolean automatic) {
        Target {
            if (!id.matches("[A-Za-z0-9_.-]+") || id.startsWith("-")) {
                throw new IllegalArgumentException("Choose a valid projection.");
            }
        }
    }

    boolean cacheable() {
        return target.automatic() && !trusted && !range.includesWorkingTree();
    }

    Comparison withApproval() { return new Comparison(target, range, true); }
}
