#!/usr/bin/env bash
# Installs a pre-commit hook that blocks commits on main.
# Run once after cloning, from Git Bash on Windows:  bash scripts/install-hooks.sh
# Note: hooks are not pushed to GitHub and can be skipped with --no-verify.
# The real protection is branch protection on GitHub.
set -e

HOOK=".git/hooks/pre-commit"

cat > "$HOOK" <<'EOF'
#!/usr/bin/env bash
branch="$(git rev-parse --abbrev-ref HEAD)"
if [ "$branch" = "main" ]; then
  echo "ERROR: direct commits on main are not allowed. Create a feature branch first." >&2
  exit 1
fi
EOF

chmod +x "$HOOK"
echo "pre-commit hook installed in $HOOK"
