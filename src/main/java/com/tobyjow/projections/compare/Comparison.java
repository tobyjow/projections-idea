package com.tobyjow.projections.compare;

public record Comparison(Target target, RevisionRange range, boolean trusted) {
    public enum Engine { JAVA, MAVEN, CLI }

    public record Target(String id, Engine engine, boolean automatic) {
        public Target {
            if (!id.matches("[A-Za-z0-9_.-]+") || id.startsWith("-")) {
                throw new IllegalArgumentException("Choose a valid projection.");
            }
        }
    }

    public boolean cacheable() {
        // The CLI reads projection definitions from the working tree even for two commits.
        return target.engine() != Engine.CLI && target.automatic() && !trusted && !range.includesWorkingTree();
    }

    public Comparison withApproval() { return new Comparison(target, range, true); }
}
