#!/usr/bin/perl
# Used by build-manual.sh. Function-and-Variable-Index.html of the HTML manual
# -> "name<TAB>Page.html#anchor" lines (assets/maxima-doc/function-index.txt),
# which the app uses to open the manual at a function.
# A name documented in several places keeps its main entry: the anchor
# without a "-N" suffix (texinfo numbers the further entries).
use strict; use warnings;
my %href;
while (my $line = <>) {
  while ($line =~ /class="printindex-index-entry"><a href="([^"]+)">(.*?)<\/a>/g) {
    my ($h, $name) = ($1, $2);
    $name =~ s/<[^>]*>//g;
    $name =~ s/&lt;/</g; $name =~ s/&gt;/>/g; $name =~ s/&quot;/"/g;
    $name =~ s/&apos;/'/g; $name =~ s/&amp;/&/g;
    next if $name eq '';
    if (!exists $href{$name} || ($href{$name} =~ /-\d+$/ && $h !~ /-\d+$/)) {
      $href{$name} = $h;
    }
  }
}
print "$_\t$href{$_}\n" for sort keys %href;
