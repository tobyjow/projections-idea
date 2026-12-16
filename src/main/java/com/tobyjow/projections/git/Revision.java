package com.tobyjow.projections.git;

public record Revision(String id, String title) {
    @Override public String toString() { return title; }

    public static boolean same(Revision left, Revision right) {
        return left != null && right != null && left.id.equals(right.id);
    }
}
