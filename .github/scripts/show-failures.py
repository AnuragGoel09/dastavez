"""Puts every failed screen test, with its reason, on the front page of the build. Without this, one has to search the log."""
import glob
import sys
import xml.etree.ElementTree as ET

folder = sys.argv[1]
files = glob.glob(f"{folder}/**/TEST-*.xml", recursive=True)
failed = 0
for file in files:
    for case in ET.parse(file).iter("testcase"):
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is None:
            continue
        failed += 1
        lines = (problem.text or problem.get("message") or "No reason was given.").strip().splitlines()
        reason = [line for line in lines if not line.lstrip().startswith(("at ", "... "))][:12]
        places = [line for line in lines if "com.anurag.dastavez" in line and line.lstrip().startswith("at ")][:6]
        text = "\n".join(reason + places)[:3000]
        text = text.replace("%", "%25").replace("\r", "").replace("\n", "%0A")
        print(f"::error title=Screen test {case.get('name')}::{text}")
if not files:
    print("::error::No screen test results were written. The virtual phone or the installation failed before the tests ran.")
elif not failed:
    print("All screen tests passed. The problem came after them: see the error about the release above.")
