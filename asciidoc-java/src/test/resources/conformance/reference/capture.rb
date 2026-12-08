#
# Copyright (c) 2020 - present - Yupiik SAS - https://www.yupiik.com
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#  http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.
#

require 'digest'
require 'fileutils'
begin
  require 'asciidoctor'
rescue LoadError
  abort 'BLOCKED: installed Ruby has no asciidoctor gem; no installation attempted'
end
abort "BLOCKED: expected Asciidoctor 2.0.26, found #{Asciidoctor::VERSION}" unless Asciidoctor::VERSION == '2.0.26'

# Deliberately limited to the ASCII, unescaped metadata format used by these manifests.
def properties(path)
  File.readlines(path, chomp: true).reject { |line| line.empty? || line.start_with?('#') }
      .to_h { |line| line.split('=', 2) }
end

if ARGV == ['--stdin']
  # Used by the optional Java replay lane. STDOUT contains only the HTML fragment.
  print Asciidoctor.convert(STDIN.read, backend: 'html5', header_footer: false,
                           safe: :secure, attributes: { 'showtitle' => false })
  exit
end
mode, manifest, output = ARGV
abort 'Usage: ruby capture.rb --capture|--verify|--refresh-provenance manifest.properties explicit-output-directory' unless
  ['--capture', '--verify', '--refresh-provenance'].include?(mode) && manifest && output && ARGV.length == 3
metadata = properties(manifest)
abort 'Unsupported manifest schema' unless metadata['schema'] == '1'
base = File.dirname(File.expand_path(manifest))
FileUtils.mkdir_p(output) if mode == '--capture'
metadata.fetch('ids').split(',').each do |id|
  next if metadata.fetch("#{id}.status") == 'blocked'
  source = File.binread(File.join(base, metadata.fetch("#{id}.source")))
  abort "Source digest mismatch: #{id}" unless Digest::SHA256.hexdigest(source) == metadata.fetch("#{id}.sha256")
  # Capture is intentionally limited to self-contained input. Includes require separately staged evidence.
  abort "Unstaged include: #{id}" if source.lines.any? { |line| line.start_with?('include::') }
  html = Asciidoctor.convert(source.force_encoding('UTF-8'), backend: 'html5', header_footer: false,
                            safe: :secure, attributes: { 'showtitle' => false })
  provenance = {
    'schema' => '1', 'processor' => 'ruby-asciidoctor', 'version' => Asciidoctor::VERSION,
    'implementation.revision' => '0b99b39c9df884d4aec13bba45f03cdbab505769',
    'runtime' => RUBY_DESCRIPTION, 'profile' => 'html5-fragment-secure',
    'source.sha256' => Digest::SHA256.hexdigest(source), 'html.sha256' => Digest::SHA256.hexdigest(html),
    'runner.sha256' => Digest::SHA256.file(__FILE__).hexdigest
  }.map { |key, value| "#{key}=#{value}\n" }.join
  html_path = File.join(output, "#{id}.html")
  provenance_path = File.join(output, "#{id}.oracle.properties")
  if mode == '--capture'
    abort "Refusing to overwrite #{html_path}; capture into a new review directory" if File.exist?(html_path) || File.exist?(provenance_path)
    File.binwrite(html_path, html)
    File.write(provenance_path, File.readlines(__FILE__).take_while { |line| line.start_with?('#') }.join + "\n" + provenance)
    puts "CAPTURED #{id} with Ruby Asciidoctor #{Asciidoctor::VERSION}"
  elsif mode == '--refresh-provenance'
    # Header/tool maintenance only: independently reconvert with pinned Ruby BEFORE updating provenance.
    # Never changes the recorded HTML and never reads Java output.
    abort "Oracle HTML changed: #{id}; use a fresh capture/review directory" unless File.binread(html_path).b == html.b
    File.write(provenance_path, File.readlines(__FILE__).take_while { |line| line.start_with?('#') }.join + "\n" + provenance)
    puts "REVALIDATED #{id} with Ruby Asciidoctor #{Asciidoctor::VERSION}"
  else
    abort "Oracle HTML changed: #{id}" unless File.binread(html_path).b == html.b
    recorded = properties(provenance_path)
    provenance.lines.each do |line|
      key, value = line.chomp.split('=', 2)
      next if key == 'runtime' # Ruby runtime may differ, but processor/version/profile/digests must not.
      abort "Provenance changed: #{id}/#{key}" unless recorded[key] == value
    end
    puts "VERIFIED #{id} with Ruby Asciidoctor #{Asciidoctor::VERSION}"
  end
end
