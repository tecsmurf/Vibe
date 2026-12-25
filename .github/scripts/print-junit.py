"""Prints each test's result, failure and captured stdout from a JUnit XML file."""
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
for case in root.iter("testcase"):
    name = f"{case.get('classname', '').split('.')[-1]}.{case.get('name')}"
    failure = case.find("failure")
    skipped = case.find("skipped")
    print(("FAIL " if failure is not None else "SKIP " if skipped is not None else "PASS ") + name)
    if failure is not None:
        print("    " + (failure.text or "")[:3000].replace("\n", "\n    "))
for tag in ("system-out", "system-err"):
    for node in root.iter(tag):
        if node.text and node.text.strip():
            print(f"---- {tag} ----\n{node.text[:20000]}")
