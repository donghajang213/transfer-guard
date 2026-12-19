{{- define "transfer-guard.vaultAnnotations" -}}
vault.hashicorp.com/agent-inject: "true"
vault.hashicorp.com/agent-pre-populate-only: "true"
vault.hashicorp.com/role: {{ .Values.vault.role | quote }}
vault.hashicorp.com/agent-inject-secret-dbpass: {{ .Values.vault.secretPath | quote }}
vault.hashicorp.com/agent-inject-file-dbpass: "DB_PASSWORD"
vault.hashicorp.com/agent-inject-template-dbpass: {{ printf "{{- with secret %q -}}{{ .Data.data.password }}{{- end -}}" .Values.vault.secretPath | quote }}
{{- end -}}
