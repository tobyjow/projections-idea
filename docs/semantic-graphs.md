# Graph-only interface

The official Infrastructure gallery illustrates a Terraform plan. A declaration-based Terraform project can use the same family of upstream resource renderers without running Terraform, but it cannot infer plan actions or resources outside the selected configuration. Java package imports, Maven dependencies, OpenAPI and infrastructure are different semantic views, not filters on a file list.

0.3.0 removes the Files tab, file comparison action and file-list fallback. Its native selector combines built-in Java/Maven support with upstream applicable and saved semantic views. Repository map/file-packing views are excluded. Java uses the compiler parser in parse-only mode, disables processors, and compares cross-package imports to types declared in the selected revisions. It does not resolve fully-qualified uses without imports, runtime calls or transitive dependencies. Git archive only reads source snapshots; it does not compile or execute the project.

Verification in the reported checkout was read-only: 328 observed packages in each revision, with 1,063 internal import edges before and 1,064 after. The upstream comparator reported three graph changes: one addition and two modifications. A separate Terraform fixture, with an unrelated projection already configured, compared via the detected Terraform declarations view and highlighted the new queue.
The IDEA 2026.3.1 sandbox opened the Java graph by default, highlighted a newly introduced internal import edge in the graph payload, and had no Files tab or file comparison action.
