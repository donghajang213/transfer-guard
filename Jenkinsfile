pipeline {
  agent {
    kubernetes {
      cloud 'kind-lab'
      defaultContainer 'jnlp'
      yamlFile 'ci/jenkins-build-pod.yaml'
    }
  }
  options {
    timeout(time: 30, unit: 'MINUTES')
    disableConcurrentBuilds()
    buildDiscarder(logRotator(numToKeepStr: '20'))
  }
  environment {
    IMAGE_REPO = 'harbor.lab.test:8443/transfer-guard/app'
  }
  stages {
    stage('jar') {
      steps {
        container('jdk') {
          sh '''
            chmod +x ./gradlew
            ./gradlew bootJar --no-daemon
            ls -l build/libs
          '''
        }
      }
    }
    stage('image') {
      steps {
        container('buildah') {
          sh '''
            TAG=$(printf '%s' "$GIT_COMMIT" | cut -c1-8)
            mkdir -p "$HOME/.config/containers"
            printf '[storage]\\ndriver = "vfs"\\n' > "$HOME/.config/containers/storage.conf"
            buildah bud -t "$IMAGE_REPO:$TAG" -f Dockerfile .
            rm -rf image-oci
            buildah push "$IMAGE_REPO:$TAG" "oci:image-oci:$TAG"
          '''
        }
      }
    }
    stage('scan') {
      steps {
        container('trivy') {
          sh '''
            trivy image --input image-oci --scanners vuln \
              --severity HIGH,CRITICAL --exit-code 3
          '''
        }
      }
    }
    stage('push') {
      steps {
        container('buildah') {
          withCredentials([usernamePassword(credentialsId: 'harbor-jenkins-robot',
                                            usernameVariable: 'HARBOR_USER',
                                            passwordVariable: 'HARBOR_PASS')]) { // gitleaks:allow
            sh '''
              TAG=$(printf '%s' "$GIT_COMMIT" | cut -c1-8)
              printf '%s' "$HARBOR_PASS" | buildah login --authfile /buildah-tmp/auth.json --username "$HARBOR_USER" --password-stdin harbor.lab.test:8443
              buildah push --authfile /buildah-tmp/auth.json --digestfile image-digest.txt "$IMAGE_REPO:$TAG" "docker://$IMAGE_REPO:$TAG"
              buildah logout --authfile /buildah-tmp/auth.json harbor.lab.test:8443
              echo "pushed $IMAGE_REPO:$TAG"
              cat image-digest.txt
            '''
          }
        }
      }
    }
    stage('sign') {
      steps {
        container('cosign') {
          withCredentials([
            file(credentialsId: 'cosign-key', variable: 'COSIGN_KEY_FILE'),
            string(credentialsId: 'cosign-password', variable: 'COSIGN_PASSWORD'),
            usernamePassword(credentialsId: 'harbor-jenkins-robot', usernameVariable: 'HARBOR_USER', passwordVariable: 'HARBOR_PASS') // gitleaks:allow
          ]) {
            sh '''
              DIGEST=$(cat image-digest.txt)
              REF="$IMAGE_REPO@$DIGEST"
              printf '%s' "$HARBOR_PASS" | cosign login harbor.lab.test:8443 --username "$HARBOR_USER" --password-stdin
              for i in $(seq 1 18); do
                if OUT=$(cosign sign --key "$COSIGN_KEY_FILE" --signing-config ci/cosign-signing-config.json --yes "$REF" 2>&1); then
                  echo "$OUT"; SIGNED=1; break
                fi
                echo "$OUT"
                echo "$OUT" | grep -qE 'scan is in "(Running|Pending)" status' || exit 1
                echo "Harbor scan still running (attempt $i/18), waiting 10s"
                sleep 10
              done
              [ "${SIGNED:-0}" = 1 ] || { echo "Harbor scan did not finish in 3 minutes"; exit 1; }
              cosign verify --key ci/cosign.pub --rekor-threshold=0 "$REF" > /dev/null
              rm -rf "$DOCKER_CONFIG"
              echo "signed and verified $REF"
            '''
          }
        }
      }
    }
  }
  post {
    success {
      archiveArtifacts artifacts: 'image-digest.txt', fingerprint: true
    }
  }
}
