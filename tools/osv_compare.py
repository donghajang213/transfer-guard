#!/usr/bin/env python3
"""CycloneDX SBOM을 읽어 OSV API에 직접 조회하고, Trivy 결과와 비교한다.

사용법: python3 tools/osv_compare.py <sbom.cdx.json> <trivy.json>
"""
import json
import sys
import urllib.request

OSV_BATCH_URL = "https://api.osv.dev/v1/querybatch"
OSV_VULN_URL = "https://api.osv.dev/v1/vulns/"
BATCH_SIZE = 100


def parse_maven_purl(purl):
    """pkg:maven/그룹/이름@버전 → ("그룹:이름", "버전")"""
    body = purl[len("pkg:maven/"):].split("?")[0].split("#")[0]
    path, version = body.rsplit("@", 1)
    group, artifact = path.split("/", 1)
    return f"{group}:{artifact}", version


def load_maven_purls(sbom_path):
    """SBOM에서 공개 Maven 라이브러리의 purl만 고른다."""
    with open(sbom_path, encoding="utf-8") as f:
        sbom = json.load(f)
    return [
        c["purl"]
        for c in sbom.get("components", [])
        if c.get("purl", "").startswith("pkg:maven/")
    ]


def post_json(url, body):
    req = urllib.request.Request(
        url,
        data=json.dumps(body).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.load(resp)


def get_json(url):
    with urllib.request.urlopen(url, timeout=30) as resp:
        return json.load(resp)


def query_osv(purls):
    """purl 목록을 100개씩 묶어 OSV에 조회한다. {purl: [OSV ID, ...]}"""
    found = {}
    for i in range(0, len(purls), BATCH_SIZE):
        chunk = purls[i:i + BATCH_SIZE]
        body = {"queries": [{"package": {"purl": p}} for p in chunk]}
        data = post_json(OSV_BATCH_URL, body)
        for purl, result in zip(chunk, data.get("results", [])):
            ids = [v["id"] for v in result.get("vulns", [])]
            if ids:
                found[purl] = ids
    return found


def to_cve_ids(osv_id, cache):
    """OSV ID(GHSA-...)를 CVE 번호로 바꾼다. CVE 별칭이 없으면 원래 ID를 쓴다."""
    if osv_id.startswith("CVE-"):
        return {osv_id}
    if osv_id not in cache:
        data = get_json(OSV_VULN_URL + osv_id)
        cves = {a for a in data.get("aliases", []) if a.startswith("CVE-")}
        cache[osv_id] = cves or {osv_id}
    return cache[osv_id]


def load_trivy(trivy_path):
    """Trivy JSON 결과에서 (라이브러리, 버전, 취약점 ID)를 모은다."""
    with open(trivy_path, encoding="utf-8") as f:
        report = json.load(f)
    found = set()
    for result in report.get("Results") or []:
        for v in result.get("Vulnerabilities") or []:
            found.add((v["PkgName"], v["InstalledVersion"], v["VulnerabilityID"]))
    return found


def main():
    if len(sys.argv) != 3:
        print("사용법: osv_compare.py <sbom.cdx.json> <trivy.json>", file=sys.stderr)
        sys.exit(2)

    purls = load_maven_purls(sys.argv[1])
    print(f"SBOM의 Maven 라이브러리: {len(purls)}개", file=sys.stderr)

    osv_found = set()
    cache = {}
    for purl, ids in query_osv(purls).items():
        name, version = parse_maven_purl(purl)
        for osv_id in ids:
            for vid in to_cve_ids(osv_id, cache):
                osv_found.add((name, version, vid))

    trivy_found = load_trivy(sys.argv[2])

    print("| 라이브러리 | 버전 | 취약점 | Trivy | OSV |")
    print("|---|---|---|---|---|")
    for name, version, vid in sorted(osv_found | trivy_found):
        t = "O" if (name, version, vid) in trivy_found else "-"
        o = "O" if (name, version, vid) in osv_found else "-"
        print(f"| {name} | {version} | {vid} | {t} | {o} |")

    both = trivy_found & osv_found
    print(
        f"\n공통 {len(both)}건, Trivy만 {len(trivy_found - osv_found)}건, "
        f"OSV만 {len(osv_found - trivy_found)}건",
        file=sys.stderr,
    )


if __name__ == "__main__":
    main()
