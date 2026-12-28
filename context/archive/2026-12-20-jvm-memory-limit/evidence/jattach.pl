#!/usr/bin/perl
# Minimal HotSpot attach (protocol v1) for a JRE image without jcmd (perl-base only):
#   perl jattach.pl <pid> <jcmd command...>     e.g. perl jattach.pl 1 VM.native_memory summary scale=MB
use strict; use IO::Socket::UNIX;
my ($pid, @cmd) = @ARGV; my $sock = "/tmp/.java_pid$pid";
unless (-S $sock) {
  my $trigger = "/proc/$pid/cwd/.attach_pid$pid"; my $f;
  unless (open($f, '>', $trigger)) { $trigger = "/tmp/.attach_pid$pid"; open($f, '>', $trigger) or die "cannot create attach file: $!"; }
  close $f; kill 'QUIT', $pid;
  for (1..10) { last if -S $sock; sleep 1 } unlink $trigger;
}
my $s = IO::Socket::UNIX->new(Type => SOCK_STREAM, Peer => $sock) or die "connect $sock: $!";
print $s join("\0", "1", "jcmd", join(' ', @cmd), "", "") . "\0";
local $/; print <$s>;
