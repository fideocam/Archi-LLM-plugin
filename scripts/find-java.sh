# Sourced by the build scripts: put a JDK on PATH when java is not already available (Homebrew on macOS).
if ! command -v java >/dev/null 2>&1; then
  for d in /opt/homebrew/opt/openjdk /usr/local/opt/openjdk /opt/homebrew/opt/openjdk@25 /opt/homebrew/opt/openjdk@21 /opt/homebrew/opt/openjdk@17; do
    if [ -x "$d/bin/java" ]; then
      JAVA_HOME="$d"
      export JAVA_HOME
      PATH="$JAVA_HOME/bin:$PATH"
      export PATH
      break
    fi
  done
fi
command -v java >/dev/null 2>&1 || { echo "No Java found. Install a JDK (e.g. brew install openjdk)."; exit 1; }
