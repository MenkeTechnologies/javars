// The JDK's throwables beyond the ones every exception program needs, which
// src/prelude.rs supplies. Each declares the constructors its JDK class does.

package java.lang;

class VirtualMachineError extends Error {
  public VirtualMachineError() { }
  public VirtualMachineError(String m) { super(m); }
  public VirtualMachineError(String m, Throwable c) { super(m, c); }
  public VirtualMachineError(Throwable c) { super(c); }
}

class StackOverflowError extends VirtualMachineError {
  public StackOverflowError() { }
  public StackOverflowError(String m) { super(m); }
}

class OutOfMemoryError extends VirtualMachineError {
  public OutOfMemoryError() { }
  public OutOfMemoryError(String m) { super(m); }
}

class InternalError extends VirtualMachineError {
  public InternalError() { }
  public InternalError(String m) { super(m); }
  public InternalError(String m, Throwable c) { super(m, c); }
  public InternalError(Throwable c) { super(c); }
}

class InterruptedException extends Exception {
  public InterruptedException() { }
  public InterruptedException(String m) { super(m); }
}

class ReflectiveOperationException extends Exception {
  public ReflectiveOperationException() { }
  public ReflectiveOperationException(String m) { super(m); }
  public ReflectiveOperationException(String m, Throwable c) { super(m, c); }
  public ReflectiveOperationException(Throwable c) { super(c); }
}

class ClassNotFoundException extends ReflectiveOperationException {
  public ClassNotFoundException() { }
  public ClassNotFoundException(String m) { super(m); }
  public ClassNotFoundException(String m, Throwable c) { super(m, c); }
}

class NoSuchMethodException extends ReflectiveOperationException {
  public NoSuchMethodException() { }
  public NoSuchMethodException(String m) { super(m); }
}

class NoSuchFieldException extends ReflectiveOperationException {
  public NoSuchFieldException() { }
  public NoSuchFieldException(String m) { super(m); }
}

class InstantiationException extends ReflectiveOperationException {
  public InstantiationException() { }
  public InstantiationException(String m) { super(m); }
}

class IllegalAccessException extends ReflectiveOperationException {
  public IllegalAccessException() { }
  public IllegalAccessException(String m) { super(m); }
}

class SecurityException extends RuntimeException {
  public SecurityException() { }
  public SecurityException(String m) { super(m); }
  public SecurityException(String m, Throwable c) { super(m, c); }
  public SecurityException(Throwable c) { super(c); }
}

class IllegalMonitorStateException extends RuntimeException {
  public IllegalMonitorStateException() { }
  public IllegalMonitorStateException(String m) { super(m); }
}

class IllegalThreadStateException extends IllegalArgumentException {
  public IllegalThreadStateException() { }
  public IllegalThreadStateException(String m) { super(m); }
}

class IllegalCallerException extends RuntimeException {
  public IllegalCallerException() { }
  public IllegalCallerException(String m) { super(m); }
  public IllegalCallerException(String m, Throwable c) { super(m, c); }
  public IllegalCallerException(Throwable c) { super(c); }
}

class LayerInstantiationException extends RuntimeException {
  public LayerInstantiationException() { }
  public LayerInstantiationException(String m) { super(m); }
  public LayerInstantiationException(String m, Throwable c) { super(m, c); }
  public LayerInstantiationException(Throwable c) { super(c); }
}

class MatchException extends RuntimeException {
  public MatchException(String m, Throwable c) { super(m, c); }
}

class TypeNotPresentException extends RuntimeException {
  public TypeNotPresentException(String m, Throwable c) { super(m, c); }
}

package java.io;
class IOError extends Error {
  public IOError(Throwable c) { super(c); }
}

class FileNotFoundException extends IOException {
  public FileNotFoundException() { }
  public FileNotFoundException(String m) { super(m); }
}

class EOFException extends IOException {
  public EOFException() { }
  public EOFException(String m) { super(m); }
}

class UnsupportedEncodingException extends IOException {
  public UnsupportedEncodingException() { }
  public UnsupportedEncodingException(String m) { super(m); }
}

class ObjectStreamException extends IOException {
  public ObjectStreamException() { }
  public ObjectStreamException(String m) { super(m); }
}

class NotSerializableException extends ObjectStreamException {
  public NotSerializableException() { }
  public NotSerializableException(String m) { super(m); }
}

class InvalidObjectException extends ObjectStreamException {
  public InvalidObjectException(String m) { super(m); }
  public InvalidObjectException(String m, Throwable c) { super(m, c); }
}

package java.nio.charset;

class CharacterCodingException extends IOException {
  public CharacterCodingException() { }
  public CharacterCodingException(String m) { super(m); }
}

class MalformedInputException extends CharacterCodingException {
  public MalformedInputException() { }
  public MalformedInputException(String m) { super(m); }
}

package java.nio.file;

class FileSystemException extends IOException {
  String file;
  String other;
  public FileSystemException(String file) { super(file); this.file = file; }
  public FileSystemException(String file, String other, String reason) {
    super((file == null ? "" : file) + (other == null ? "" : " -> " + other) + (reason == null ? "" : ": " + reason));
    this.file = file;
    this.other = other;
  }
  public String getFile() { return file == null ? getMessage() : file; }
  public String getOtherFile() { return other; }
}

class NoSuchFileException extends FileSystemException {
  public NoSuchFileException(String file) { super(file); }
  public NoSuchFileException(String file, String other, String reason) { super(file, other, reason); }
}

class FileAlreadyExistsException extends FileSystemException {
  public FileAlreadyExistsException(String file) { super(file); }
  public FileAlreadyExistsException(String file, String other, String reason) { super(file, other, reason); }
}

class DirectoryNotEmptyException extends FileSystemException {
  public DirectoryNotEmptyException(String file) { super(file); }
}

class AccessDeniedException extends FileSystemException {
  public AccessDeniedException(String file) { super(file); }
  public AccessDeniedException(String file, String other, String reason) { super(file, other, reason); }
}

class NotDirectoryException extends FileSystemException {
  public NotDirectoryException(String file) { super(file); }
}

class InvalidPathException extends IllegalArgumentException {
  String input;
  public InvalidPathException(String input, String reason) { super(reason + ": " + input); this.input = input; }
  public String getInput() { return input; }
}

package java.util.concurrent;

class ExecutionException extends Exception {
  public ExecutionException() { }
  public ExecutionException(String m) { super(m); }
  public ExecutionException(String m, Throwable c) { super(m, c); }
  public ExecutionException(Throwable c) { super(c); }
}

class TimeoutException extends Exception {
  public TimeoutException() { }
  public TimeoutException(String m) { super(m); }
  public TimeoutException(String m, Throwable c) { super(m, c); }
  public TimeoutException(Throwable c) { super(c); }
}

class CancellationException extends IllegalStateException {
  public CancellationException() { }
  public CancellationException(String m) { super(m); }
}

class CompletionException extends RuntimeException {
  public CompletionException() { }
  public CompletionException(String m) { super(m); }
  public CompletionException(String m, Throwable c) { super(m, c); }
  public CompletionException(Throwable c) { super(c); }
}

class RejectedExecutionException extends RuntimeException {
  public RejectedExecutionException() { }
  public RejectedExecutionException(String m) { super(m); }
  public RejectedExecutionException(String m, Throwable c) { super(m, c); }
  public RejectedExecutionException(Throwable c) { super(c); }
}

class BrokenBarrierException extends Exception {
  public BrokenBarrierException() { }
  public BrokenBarrierException(String m) { super(m); }
}

package java.util;

class MissingResourceException extends RuntimeException {
  String className;
  String key;
  public MissingResourceException(String m, String className, String key) { super(m); this.className = className; this.key = key; }
  public String getClassName() { return className; }
  public String getKey() { return key; }
}

class InvalidPropertiesFormatException extends IOException {
  public InvalidPropertiesFormatException(String m) { super(m); }
  public InvalidPropertiesFormatException(Throwable c) { super(c); }
}

class DuplicateFormatFlagsException extends IllegalFormatException {
  public DuplicateFormatFlagsException(String m) { super(m); }
}

package java.time;

class DateTimeException extends RuntimeException {
  public DateTimeException(String m) { super(m); }
  public DateTimeException(String m, Throwable c) { super(m, c); }
}

package java.time.format;

class DateTimeParseException extends DateTimeException {
  String parsed;
  int index;
  public DateTimeParseException(String m, CharSequence parsed, int index) { super(m); this.parsed = parsed.toString(); this.index = index; }
  public DateTimeParseException(String m, CharSequence parsed, int index, Throwable c) { super(m, c); this.parsed = parsed.toString(); this.index = index; }
  public String getParsedString() { return parsed; }
  public int getErrorIndex() { return index; }
}

package java.time.temporal;

class UnsupportedTemporalTypeException extends DateTimeException {
  public UnsupportedTemporalTypeException(String m) { super(m); }
  public UnsupportedTemporalTypeException(String m, Throwable c) { super(m, c); }
}

package java.time.zone;

class ZoneRulesException extends DateTimeException {
  public ZoneRulesException(String m) { super(m); }
  public ZoneRulesException(String m, Throwable c) { super(m, c); }
}

package java.security;

class GeneralSecurityException extends Exception {
  public GeneralSecurityException() { }
  public GeneralSecurityException(String m) { super(m); }
  public GeneralSecurityException(String m, Throwable c) { super(m, c); }
  public GeneralSecurityException(Throwable c) { super(c); }
}

class NoSuchAlgorithmException extends GeneralSecurityException {
  public NoSuchAlgorithmException() { }
  public NoSuchAlgorithmException(String m) { super(m); }
  public NoSuchAlgorithmException(String m, Throwable c) { super(m, c); }
  public NoSuchAlgorithmException(Throwable c) { super(c); }
}

class InvalidKeyException extends GeneralSecurityException {
  public InvalidKeyException() { }
  public InvalidKeyException(String m) { super(m); }
  public InvalidKeyException(String m, Throwable c) { super(m, c); }
  public InvalidKeyException(Throwable c) { super(c); }
}

package java.text;

class ParseException extends Exception {
  int offset;
  public ParseException(String m, int offset) { super(m); this.offset = offset; }
  public int getErrorOffset() { return offset; }
}

package java.net;

class URISyntaxException extends Exception {
  String input;
  String reason;
  int index;
  public URISyntaxException(String input, String reason) { this(input, reason, -1); }
  public URISyntaxException(String input, String reason, int index) { super(reason + (index > -1 ? " at index " + index : "") + ": " + input); this.input = input; this.reason = reason; this.index = index; }
  public String getInput() { return input; }
  public String getReason() { return reason; }
  public int getIndex() { return index; }
}

class MalformedURLException extends IOException {
  public MalformedURLException() { }
  public MalformedURLException(String m) { super(m); }
}

class UnknownHostException extends IOException {
  public UnknownHostException() { }
  public UnknownHostException(String m) { super(m); }
}

class SocketException extends IOException {
  public SocketException() { }
  public SocketException(String m) { super(m); }
  public SocketException(String m, Throwable c) { super(m, c); }
  public SocketException(Throwable c) { super(c); }
}

class ConnectException extends SocketException {
  public ConnectException() { }
  public ConnectException(String m) { super(m); }
}

class SocketTimeoutException extends IOException {
  public SocketTimeoutException() { }
  public SocketTimeoutException(String m) { super(m); }
  public SocketTimeoutException(String m, Throwable c) { super(m, c); }
  public SocketTimeoutException(Throwable c) { super(c); }
}

package java.sql;

class SQLException extends Exception {
  public SQLException() { }
  public SQLException(String m) { super(m); }
  public SQLException(String m, Throwable c) { super(m, c); }
  public SQLException(Throwable c) { super(c); }
}

package java.io;

class UncheckedIOException extends RuntimeException {
  public UncheckedIOException(String m, IOException c) { super(m, c); }
  public UncheckedIOException(IOException c) { super(c); }
  public IOException getCause() { return (IOException) super.getCause(); }
}
