"""Generate API reference from the shipped AARs and summarize JaCoCo reports."""
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET
import zipfile

out = Path("build/reference")
out.mkdir(parents=True, exist_ok=True)
package = "io.github.qusamulab.karakuri"
sections = {
    "scope": "ValueBank Kind FieldQuery QueryInput Reading DebugSession Preview Widget EditRecord GameApi GameLink EngineBridge Karakuri ScriptFiles",
    "studio": "GameHost StudioPlugin StudioModel StudioKt Page Point Alarm",
}
docs = ["# karakuri API", "## JavaScript", "```ts",
        Path("integrations/typescript/karakuri.d.ts").read_text().strip(), "```"]
for module, names in sections.items():
    base = Path(module) / "build"
    jar = Path("build") / (module + ".jar")
    with zipfile.ZipFile(base / f"outputs/aar/{module}-release.aar") as archive:
        jar.write_bytes(archive.read("classes.jar"))
    prefix = package + (".studio" if module == "studio" else "") + "."
    args = ["javap", "-public", "-classpath", str(jar)] + [prefix+n for n in names.split()]
    public = subprocess.check_output(args, text=True)
    docs.extend([f"## {module}", "JVM signatures from the Android library.", "```java"])
    for line in public.splitlines():
        if line.startswith("Compiled from") or "$" in line or " static final " in line and " Companion;" in line:
            continue
        docs.append(line.replace(package + ".", "").replace("java.lang.", ""))
    docs.append("```")
    report = ET.parse(base / "reports/coverage/test/debug/report.xml")
    line = report.find("./counter[@type='LINE']")
    covered = int(line.attrib["covered"])
    total = covered + int(line.attrib["missed"])
    print(f"- {module} unit test line coverage {covered}/{total} ({covered/total:.1%})")
(out / "api.md").write_text("\n".join(docs) + "\n")
