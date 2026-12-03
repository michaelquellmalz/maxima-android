#!/usr/bin/perl
# Used by build-manual.sh. The pages of the HTML manual -> one line per
# function: "name<TAB>(args)<TAB>(args)..." (assets/maxima-doc/signatures.txt),
# with the argument lists of its definition lines in the manual's order, e.g.
#   integrate	(expr, x)	(expr, x, a, b)
# The app shows them with the completion suggestions and inserts one as a
# template.
use strict; use warnings;

sub plain {
  my ($s) = @_;
  $s =~ s/<[^>]*>//g;
  $s =~ s/&nbsp;/ /g; $s =~ s/&hellip;/\x{2026}/g; $s =~ s/&lt;/</g;
  $s =~ s/&gt;/>/g; $s =~ s/&quot;/"/g; $s =~ s/&apos;/'/g;
  $s =~ s/&[lr]squo;/'/g; $s =~ s/&[lr]dquo;/"/g;
  $s =~ s/&#(\d+);/chr($1)/ge; $s =~ s/&amp;/&/g;
  $s =~ s/\s+/ /g; $s =~ s/^ //; $s =~ s/ $//;
  return $s;
}

my (%sigs, %seen, @order);
for my $file (sort @ARGV) {
  open(my $fh, '<:encoding(UTF-8)', $file) or die "$file: $!";
  local $/; my $page = <$fh>; close $fh;
  # Definition lines: <dt class="deffn ..."> (texinfo 7.2 adds classes such
  # as "def-line" that 7.1 does not write, so the class is matched loosely).
  while ($page =~ /<dt\b[^>]*\bclass="(?:[^"]*\s)?deffnx?(?:\s[^"]*)?"[^>]*>(.*?)<\/dt>/gs) {
    my $dt = $1;
    next unless $dt =~ /<strong\b[^>]*>(.*?)<\/strong>(.*)$/s;
    my ($name, $rest) = (plain($1), $2);
    next if $name eq '' || $name =~ /\s/;
    $rest =~ s/<a\b[^>]*class="copiable[^"]*".*$//s;
    # several forms are given as "<br> <b>name</b> (args)" each
    for my $part (split /<br\s*\/?>/, $rest) {
      $part =~ s/<b\b[^>]*>.*?<\/b>//g;
      my $args = plain($part);
      next unless $args =~ /^\(.*\)$/;
      next if $seen{"$name\t$args"}++;
      push @order, $name unless $sigs{$name};
      push @{$sigs{$name}}, $args;
    }
  }
}
binmode STDOUT, ':encoding(UTF-8)';
print join("\t", $_, @{$sigs{$_}}), "\n" for sort @order;
