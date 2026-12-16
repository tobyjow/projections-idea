package com.tobyjow.projections;

record Revision(String id, String title) {
    @Override public String toString() { return title; }

    static boolean same(Revision left, Revision right) {
        return left != null && right != null && left.id.equals(right.id);
    }
}
