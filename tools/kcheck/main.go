// kcheck: 파드 설정에서 privileged, root 실행, hostPath, 리소스 제한 누락을 찾는다.
// -f 로 매니페스트 파일을, -n/-A 로 클러스터에 떠 있는 파드를 검사한다.
// 위반이 하나라도 있으면 exit 1, 실행 오류는 exit 2.
package main

import (
	"context"
	"flag"
	"fmt"
	"os"
	"sort"
	"strings"
	"text/tabwriter"

	corev1 "k8s.io/api/core/v1"
	metav1 "k8s.io/apimachinery/pkg/apis/meta/v1"
	"k8s.io/client-go/kubernetes"
	"k8s.io/client-go/tools/clientcmd"
	"sigs.k8s.io/yaml"
)

type finding struct {
	Namespace, Pod, Container, Check, Detail string
}

type multiFlag []string

func (m *multiFlag) String() string     { return strings.Join(*m, ",") }
func (m *multiFlag) Set(v string) error { *m = append(*m, v); return nil }

func main() {
	namespace := flag.String("n", "", "검사할 네임스페이스 (비우면 kubeconfig의 현재 네임스페이스)")
	all := flag.Bool("A", false, "모든 네임스페이스 검사")
	var files multiFlag
	flag.Var(&files, "f", "클러스터 대신 검사할 Pod 매니페스트 파일 (여러 번 지정 가능)")
	flag.Parse()

	var pods []corev1.Pod
	var err error
	if len(files) > 0 {
		pods, err = loadFiles(files)
	} else {
		pods, err = listPods(*namespace, *all)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "error:", err)
		os.Exit(2)
	}

	var findings []finding
	bad := map[string]bool{}
	for i := range pods {
		for _, f := range checkPod(&pods[i]) {
			findings = append(findings, f)
			bad[f.Namespace+"/"+f.Pod] = true
		}
	}
	sort.Slice(findings, func(i, j int) bool {
		a, b := findings[i], findings[j]
		if a.Namespace != b.Namespace {
			return a.Namespace < b.Namespace
		}
		if a.Pod != b.Pod {
			return a.Pod < b.Pod
		}
		return a.Check < b.Check
	})

	w := tabwriter.NewWriter(os.Stdout, 0, 0, 2, ' ', 0)
	fmt.Fprintln(w, "NAMESPACE\tPOD\tCONTAINER\tCHECK\tDETAIL")
	for _, f := range findings {
		fmt.Fprintf(w, "%s\t%s\t%s\t%s\t%s\n", f.Namespace, f.Pod, f.Container, f.Check, f.Detail)
	}
	w.Flush()
	fmt.Printf("\n검사한 파드 %d개, 위반 %d건 (파드 %d개)\n", len(pods), len(findings), len(bad))
	if len(findings) > 0 {
		os.Exit(1)
	}
}

func loadFiles(paths []string) ([]corev1.Pod, error) {
	var pods []corev1.Pod
	for _, p := range paths {
		data, err := os.ReadFile(p)
		if err != nil {
			return nil, err
		}
		var pod corev1.Pod
		if err := yaml.Unmarshal(data, &pod); err != nil {
			return nil, fmt.Errorf("%s: %w", p, err)
		}
		if pod.Kind != "Pod" {
			return nil, fmt.Errorf("%s: kind %q는 지원하지 않음 (Pod만)", p, pod.Kind)
		}
		if pod.Namespace == "" {
			pod.Namespace = "(file)"
		}
		pods = append(pods, pod)
	}
	return pods, nil
}

func listPods(namespace string, all bool) ([]corev1.Pod, error) {
	rules := clientcmd.NewDefaultClientConfigLoadingRules()
	cc := clientcmd.NewNonInteractiveDeferredLoadingClientConfig(rules, &clientcmd.ConfigOverrides{})
	cfg, err := cc.ClientConfig()
	if err != nil {
		return nil, err
	}
	if all {
		namespace = ""
	} else if namespace == "" {
		if namespace, _, err = cc.Namespace(); err != nil {
			return nil, err
		}
	}
	cs, err := kubernetes.NewForConfig(cfg)
	if err != nil {
		return nil, err
	}
	list, err := cs.CoreV1().Pods(namespace).List(context.Background(), metav1.ListOptions{})
	if err != nil {
		return nil, err
	}
	var pods []corev1.Pod
	for _, p := range list.Items {
		if p.Status.Phase == corev1.PodSucceeded || p.Status.Phase == corev1.PodFailed {
			continue
		}
		pods = append(pods, p)
	}
	return pods, nil
}

func checkPod(p *corev1.Pod) []finding {
	var out []finding
	add := func(container, check, detail string) {
		out = append(out, finding{p.Namespace, p.Name, container, check, detail})
	}

	for _, v := range p.Spec.Volumes {
		if v.HostPath != nil {
			add("-", "HOSTPATH", fmt.Sprintf("volume %s -> %s", v.Name, v.HostPath.Path))
		}
	}

	containers := append([]corev1.Container{}, p.Spec.InitContainers...)
	containers = append(containers, p.Spec.Containers...)
	for _, c := range containers {
		sc := c.SecurityContext
		if sc != nil && sc.Privileged != nil && *sc.Privileged {
			add(c.Name, "PRIVILEGED", "securityContext.privileged=true")
		}

		uid, nonRoot := effectiveUser(p.Spec.SecurityContext, sc)
		switch {
		case uid != nil && *uid == 0:
			add(c.Name, "ROOT", "runAsUser=0")
		case uid == nil && !nonRoot:
			add(c.Name, "ROOT", "runAsUser 미지정, runAsNonRoot 아님 (이미지 기본 사용자가 root일 수 있음)")
		}

		var missing []string
		if _, ok := c.Resources.Requests[corev1.ResourceCPU]; !ok {
			missing = append(missing, "requests.cpu")
		}
		if _, ok := c.Resources.Requests[corev1.ResourceMemory]; !ok {
			missing = append(missing, "requests.memory")
		}
		if _, ok := c.Resources.Limits[corev1.ResourceMemory]; !ok {
			missing = append(missing, "limits.memory")
		}
		if len(missing) > 0 {
			add(c.Name, "NO_RESOURCES", strings.Join(missing, ", "))
		}
	}
	return out
}

// 컨테이너 설정이 파드 설정을 덮어쓴다.
func effectiveUser(psc *corev1.PodSecurityContext, sc *corev1.SecurityContext) (*int64, bool) {
	var uid *int64
	nonRoot := false
	if psc != nil {
		uid = psc.RunAsUser
		if psc.RunAsNonRoot != nil {
			nonRoot = *psc.RunAsNonRoot
		}
	}
	if sc != nil {
		if sc.RunAsUser != nil {
			uid = sc.RunAsUser
		}
		if sc.RunAsNonRoot != nil {
			nonRoot = *sc.RunAsNonRoot
		}
	}
	return uid, nonRoot
}
