;;; (setq *maxima-dir* "path/maxima-5.X.Y") will be added before here.
;;; @FILESDIR@ is replaced with the app's internal files directory on install.
(if (not (probe-file *maxima-dir*)) (quit))
#|
/*
    Copyright 2012, 2013 Yasuaki Honda (yasuaki.honda@gmail.com)
    This file is part of MaximaOnAndroid.

    MaximaOnAndroid is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 2 of the License, or
    (at your option) any later version.

    MaximaOnAndroid is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with MaximaOnAndroid.  If not, see <http://www.gnu.org/licenses/>.
*/
|#

;;; The workarounds this file used to carry for Maxima 5.41 (fib, apply1,
;;; risplit, facrplus, zn_log, ...) were removed for Maxima 5.50, whose
;;; own code is newer. The original file is kept in docs/init-5.41-original.lisp.
;;;
;;; How the app talks to Maxima (see MaximaSession.java):
;;;   - every prompt ends with the character U+0004;
;;;   - every displayed result is sent as
;;;       U+0002 label U+001F TeX U+001F one-line input form U+0003
;;;     (label is empty for results without an output label);
;;;   - describe(name) and "? name" send U+0005 name U+0003, and the app
;;;     opens the manual there.

;;; Run a form; report but do not stop on errors, so one broken
;;; setting cannot keep Maxima from starting.
(defmacro moa-try (&body body)
  `(handler-case (progn ,@body)
     (error (e) (format t "~&MoA init warning: ~A~%" e))))

;;; Let the app find this process (to interrupt a computation).
(moa-try
  (with-open-file (s "@FILESDIR@/maxima.pid" :direction :output
                     :if-exists :supersede :if-does-not-exist :create)
    (format s "~D~%" (si:getpid))))

;;; set up maxima_tempdir and the installation layout
(ensure-directories-exist "@FILESDIR@/")

(defun maxima::getpid () (si::getpid))
(defun maxima-getenv (a)
    (cond ((string-equal a "MAXIMA_PREFIX") *maxima-dir*)
          ((string-equal a "MAXIMA_TEMPDIR") "@FILESDIR@/")
          (t (si:getenv a))))
(moa-try (setq *maxima-default-layout-autotools* "false"))
(setq *autoconf-prefix* *maxima-dir*)
(setq *maxima-source-root* *maxima-dir*)
(setq *maxima-prefix* *maxima-dir*)
(set-pathnames)
;;; The app waits for this character to know that Maxima is ready.
(setq *prompt-suffix* (format nil "~A" (code-char 4)))

;;; There is no C compiler on the phone: let compile() and translate()
;;; use ECL's bytecodes compiler instead of failing.
(moa-try
  (require :bytecmp)
  (funcall (intern "INSTALL-BYTECODES-COMPILER" "EXT")))

;;; Maxima's defsystem (draw, lapack, ...) names its compiled files *.fas,
;;; which ECL loads as native code. Files written by the bytecodes compiler
;;; are loaded here instead. (si::load-bytecodes is not used: it runs the
;;; code with *package* bound to COMMON-LISP, so DEFSTRUCT accessors of
;;; files without IN-PACKAGE end up in the wrong package.)
(defvar *moa-native-fas-loader*
  (cdr (assoc "fas" ext:*load-hooks* :test #'equal)))
(defun moa-load-bytecodes (file)
  (let ((pkg *package*) (rt *readtable*))
    (with-open-file (s file)
      (loop
        (let ((forms (si::with-ecl-io-syntax (read s nil :eof))))
          (when (eq forms :eof) (return nil))   ; nil: success for LOAD
          (let ((*package* pkg) (*readtable* rt))
            (dolist (f forms) (funcall f))
            (setq pkg *package* rt *readtable*)))))))
(defun moa-load-fas (file &rest args)
  (if (with-open-file (s file :element-type '(unsigned-byte 8))
        (eql (read-byte s nil) #x7f))   ; ELF: native code
      (apply *moa-native-fas-loader* file args)
      (moa-load-bytecodes file)))
(moa-try
  (when *moa-native-fas-loader*
    (push (cons "fas" 'moa-load-fas) ext:*load-hooks*)))

;;; Android has no /bin/sh. Maxima runs gnuplot (and system()) through a
;;; shell, so use Android's.
(defun $system (&rest args)
  (let ((cmd (format nil "~{~a~^ ~}" args)))
    (multiple-value-bind (stream code)
        (ext:run-program "/system/bin/sh" (list "-c" cmd)
                         :input nil :output *standard-output* :wait t)
      (declare (ignore stream))
      code)))

;;; Share packages that cannot be loaded here: their functions (translated
;;; from Fortran) are too large for ECL's bytecodes compiler, and the phone
;;; has no C compiler. Say so instead of failing with an obscure error.
(defvar *moa-unavailable-packages*
  '("lapack" "cobyla" "fmin_cobyla" "bf_fmin_cobyla" "fftpack5"))
(defvar *moa-maxima-load* (symbol-function '$load))
(setf (symbol-function '$load)
      (lambda (filename)
        (let ((name (ignore-errors
                     (string-downcase (pathname-name (pathname ($sconcat filename)))))))
          (if (and name (member name *moa-unavailable-packages* :test #'string=))
              (merror "load: the package ~A is not available in Maxima on Android:~%~
                       it cannot be compiled on the phone."
                      name)
              (funcall *moa-maxima-load* filename)))))

;;; describe(cmd) / ? cmd: the info files are not installed; ask the app
;;; to open the manual at cmd instead (U+0005 name U+0003, see the header).
(defmspec $describe (x)
  (let ((topic (cadr x)))
    (format t "~C~A~C" (code-char 5)
            (moa-strip-controls (if topic ($sconcat topic) ""))
            (code-char 3))
    (finish-output)
    t))

;;; ---------------------------------------------------------------------
;;; TeX output for MathJax.
;;; Maxima puts strings and characters into \mbox{...} without escaping
;;; anything, which breaks for $, {, \ and friends. Write plain text runs
;;; as \text{...} and the special characters as math symbols instead.
(defun moa-tex-text (s)
  (let ((out (make-string-output-stream))
        (run (make-string-output-stream)))
    (flet ((flush-run ()
             (let ((r (get-output-stream-string run)))
               (when (plusp (length r))
                 (format out "\\text{~A}" r)))))
      (loop for c across s do
        (let ((rep (case c
                     (#\\ "\\backslash ") (#\{ "\\{") (#\} "\\}")
                     (#\$ "\\$") (#\% "\\%") (#\& "\\&") (#\# "\\#")
                     (#\_ "\\_") (#\^ "\\hat{\\ }") (#\~ "\\sim ")
                     (t nil))))
          (if rep
              (progn (flush-run) (write-string rep out))
              (write-char c run))))
      (flush-run))
    (get-output-stream-string out)))

;;; Maxima has already put a backslash before $ % & _ # in strings.
(defun moa-unquote (s)
  (with-output-to-string (out)
    (let ((n (length s)) (i 0))
      (loop while (< i n) do
        (let ((c (char s i)))
          (when (and (char= c #\\) (< (1+ i) n)
                     (find (char s (1+ i)) "$%&_#"))
            (incf i)
            (setq c (char s i)))
          (write-char c out)
          (incf i))))))

(defun tex-string (x)
  (cond ((equal x "") "")
        ((eql (elt x 0) #\\) x)
        (t (moa-tex-text (moa-unquote x)))))

(defun tex-char (x)
  (moa-tex-text (string x)))

;;; One-line input form of an expression, used for "copy as input".
(defun moa-input-form (expr)
  (let (($stringdisp t))
    (declare (special $stringdisp))
    (coerce (mstring expr) 'string)))

(defun moa-strip-controls (s)
  ;; the protocol characters must not appear inside a field
  (substitute-if #\space
                 #'(lambda (c) (member (char-code c) '(2 3 4 5 31)))
                 s))

;;; Results are sent to the app as TeX (see the header of this file).
;;; With display2d:false Maxima's normal one-line output is used instead.
(defun moa-display (form)
  ;; Error messages and warnings (see *error-output* below) are plain text.
  (when (eq *standard-output* *error-output*)
    (let ((*alt-display2d* nil) ($display2d nil))
      (declare (special $display2d))
      (displa form))
    (return-from moa-display nil))
  (let* ((labelled (and (consp form) (consp (car form))
                        (eq (caar form) 'mlabel)))
         (label (and labelled (second form)))
         (expr (if labelled (third form) form))
         (tex (handler-case ($tex1 expr) (error () nil))))
    (if (null tex)
        (let ((*alt-display2d* nil) ($display2d nil))
          (declare (special $display2d))
          (displa form))
        (format t "~C~A~C~A~C~A~C"
                (code-char 2)
                (if label
                    (moa-strip-controls (coerce (mstring label) 'string))
                    "")
                (code-char 31)
                (moa-strip-controls tex)
                (code-char 31)
                (moa-strip-controls
                 (handler-case (moa-input-form expr) (error () "")))
                (code-char 3))))
  (finish-output))

(setq *alt-display2d* 'moa-display)

;;; Maxima 5.50 writes error messages and warnings to *error-output*, which
;;; the app does not show. Send them to standard output, through a separate
;;; stream object so that moa-display can tell them apart.
(setq *error-output* (make-broadcast-stream *standard-output*))

;;; Scripts in the app's files directory can be loaded by name
(let ((top (pop $file_search_maxima)))
    (push "@FILESDIR@/maxima-user/$$$.{mac,mc,txt}" $file_search_maxima)
    (push top $file_search_maxima))
;;; lisp-utils/defsystem.lisp (used by lapack, cobyla, affine, ...)
(setq $file_search_lisp
      ($append $file_search_lisp
               (list '(mlist) (concatenate 'string *maxima-dir* "/###"))))

;;; always save support (Session menu)
(defvar *save_file* "@FILESDIR@/saveddata")
(defun $ssave () (meval `(($save) ,*save_file* $labels ((mequal) $linenum $linenum))) t)
(defun $srestore () (load *save_file*) t)

(setq $in_netmath nil)

;;; plot2d leaves a randomly named *.gnuplot file per plot; remove those of
;;; earlier sessions.
(moa-try
  (dolist (f (directory "@FILESDIR@/*.gnuplot"))
    (delete-file f)))

;;; Plots: Maxima writes maxout<pid>.gnuplot and runs gnuplot (the app's
;;; libgnuplot.so, passed in MOA_GNUPLOT) on it, which writes maxout.html.
;;; The app shows maxout.html when it changes.
(moa-try
  (let ((gp (si:getenv "MOA_GNUPLOT")))
    (when gp (setq $gnuplot_command gp)))
  ($set_plot_option '((mlist) $plot_format $gnuplot))
  ($set_plot_option '((mlist) $gnuplot_term $canvas))
  ($set_plot_option '((mlist) $gnuplot_out_file "@FILESDIR@/maxout.html")))

(let (($loadprint nil))
  (declare (special $loadprint))
  (moa-try ($load '$stringproc))
  (moa-try
    ($load '$draw)
    ($set_draw_defaults
       '((mequal simp) $terminal $canvas)
       '((mequal simp) $file_name "@FILESDIR@/maxout")))
)

;;; Optional user start-up file: @FILESDIR@/maxima-init.mac
(if (probe-file "@FILESDIR@/maxima-init.mac")
    (moa-try ($load "@FILESDIR@/maxima-init.mac")))
