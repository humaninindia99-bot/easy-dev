class Easydev < Formula
  desc "Terminal-first AI coding agent"
  homepage "https://github.com/humaninindia99-bot/easy-dev"
  version "0.1.0"
  on_macos do
    url "https://github.com/humaninindia99-bot/easy-dev/releases/download/v#{version}/easydev-darwin-arm64"
    sha256 "REPLACE_WITH_RELEASE_SHA256"
  end
  on_linux do
    url "https://github.com/humaninindia99-bot/easy-dev/releases/download/v#{version}/easydev-linux-x64"
    sha256 "REPLACE_WITH_RELEASE_SHA256"
  end
  def install
    bin.install Dir["easydev-*"].first => "easydev"
    bin.install_symlink bin/"easydev" => "ed"
  end
  test { assert_match version.to_s, shell_output("#{bin}/easydev --version") }
end
