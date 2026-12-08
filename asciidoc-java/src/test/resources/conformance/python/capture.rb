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

require 'asciidoctor'; require 'digest'
abort 'BLOCKED: expected Asciidoctor 2.0.26' unless Asciidoctor::VERSION == '2.0.26'; source, backend, standalone, attributes, metadata = ARGV
abort 'Expected five explicit arguments' unless ARGV.length == 5; attrs = attributes.split('|').to_h { |entry| entry.split('=', 2) }; attrs['showtitle'] = false
doc = Asciidoctor.load_file(source, backend: backend, safe: :safe, base_dir: File.dirname(source), header_footer: standalone == 'true', attributes: attrs)
html = doc.convert
File.write(metadata, "processor=ruby-asciidoctor\nversion=#{Asciidoctor::VERSION}\n" \
                     "runtime=#{RUBY_DESCRIPTION}\nsafe=SAFE\nbackend=#{backend}\n" \
                     "standalone=#{standalone}\ncompat_mode=#{doc.compat_mode}\n" \
                     "source.sha256=#{Digest::SHA256.file(source).hexdigest}\n")
STDOUT.write(html)

# This profile is intentionally include-capable SAFE, not the existing SECURE oracle.
# The caller supplies a network-disabled filesystem namespace; SAFE alone is not a sandbox.
