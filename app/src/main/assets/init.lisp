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
;;;     opens the manual there;
;;;   - each new plot is sent as U+0006 path-of-an-SVG-file U+0003.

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

;;; Plots go to this file (see the plot settings below). After gnuplot
;;; has run, the plot is moved to plots/ under a new name and announced to
;;; the app, which shows it in the worksheet.
(defvar *moa-plot-file* "@FILESDIR@/maxout.svg")
(defvar *moa-plot-count* 0)
(defun moa-take-plot ()
  (let ((f (probe-file *moa-plot-file*)))
    (when f
      (let ((dest (format nil "@FILESDIR@/plots/plot-~D-~D.svg"
                          (si:getpid) (incf *moa-plot-count*))))
        (ensure-directories-exist dest)
        (rename-file f dest)
        (format t "~C~A~C" (code-char 6) dest (code-char 3))
        (finish-output)))))

;;; Android has no /bin/sh. Maxima runs gnuplot (and system()) through a
;;; shell, so use Android's.
(defun $system (&rest args)
  (let ((cmd (format nil "~{~a~^ ~}" args)))
    (multiple-value-bind (stream code)
        (ext:run-program "/system/bin/sh" (list "-c" cmd)
                         :input nil :output *standard-output* :wait t)
      (declare (ignore stream))
      (moa-try (moa-take-plot))
      code)))
;;; Maxima's compiled code (plot2d, plot3d, ...) calls the implementation
;;; function directly, not $system.
(when (fboundp 'system-impl)
  (setf (symbol-function 'system-impl) (symbol-function '$system)))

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

;;; Products: Maxima separates all factors with a thin space, so 2*3^(3/2)
;;; looks like 23^(3/2) and 27*5^x like 275^x. Put a centred dot before a
;;; factor that starts with a digit (a number, or a number to a power that
;;; is not written as a root); everything else keeps the thin space.
(defun moa-digit-factor-p (e)
  (or (and (numberp e) (not (minusp e)))
      (and (consp e) (eq (caar e) 'bigfloat))
      (and (consp e) (eq (caar e) 'mexpt) (numberp (cadr e))
           (not (alike1 (caddr e) '((rat simp) 1 2)))
           (not (alike1 (caddr e) '((rat) 1 2))))))

(defun moa-tex-mtimes (x l r)
  (let ((y (cdr x)) (ext-lop lop) (ext-rop rop) (op (caar x)))
    (if (or (null y) (null (cdr y)))
        (tex-function x l r t)
        (do ((nl) (lop ext-lop op) (rop op (if (null (cdr y)) ext-rop op)))
            ((null (cdr y)) (append nl (tex (car y) l r lop rop)))
          (setq nl (append nl (tex (car y) l
                                   (list (if (moa-digit-factor-p (cadr y)) "\\cdot " "\\,"))
                                   lop rop))
                y (cdr y)
                l nil)))))

(defprop mtimes moa-tex-mtimes tex)

;;; One-line input form of an expression, used for "copy as input".
(defun moa-input-form (expr)
  (let (($stringdisp t))
    (declare (special $stringdisp))
    (coerce (mstring expr) 'string)))

(defun moa-strip-controls (s)
  ;; the protocol characters must not appear inside a field
  (substitute-if #\space
                 #'(lambda (c) (member (char-code c) '(2 3 4 5 6 31)))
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
    (delete-file f))
  (when (probe-file *moa-plot-file*) (delete-file *moa-plot-file*)))

;;; Plots: Maxima writes a gnuplot script and runs gnuplot (the app's
;;; libgnuplot.so, passed in MOA_GNUPLOT) on it, which writes the plot as
;;; SVG to maxout.svg. The app shows maxout.svg in the worksheet when it
;;; changes. (Users can still name their own file with svg_file or
;;; file_name; such plots are only saved, not shown.)
(defvar *moa-svg-term*
  "set term svg size 560,420 font \",15\" enhanced background rgb \"white\"")
;;; gnuplot is started with libgnuplot-preload.so loaded first (passed in
;;; MOA_GNUPLOT_PRELOAD): it replaces setuid and tmpfile, which do not
;;; work in an app (see engine/gnuplot-preload.c).
(moa-try
  (let ((gp (si:getenv "MOA_GNUPLOT"))
        (pre (si:getenv "MOA_GNUPLOT_PRELOAD")))
    (when gp
      (setq $gnuplot_command
            (if pre (format nil "LD_PRELOAD=~a ~a" pre gp) gp))))
  ($set_plot_option '((mlist) $plot_format $gnuplot))
  ($set_plot_option '((mlist) $svg_file "@FILESDIR@/maxout.svg"))
  ($set_plot_option `((mlist) $gnuplot_svg_term_command ,*moa-svg-term*)))

(let (($loadprint nil))
  (declare (special $loadprint))
  (moa-try ($load '$stringproc))
  (moa-try
    ($load '$draw)
    ($set_draw_defaults
       '((mequal simp) $terminal $svg)
       '((mequal simp) $dimensions ((mlist simp) 560 420))
       '((mequal simp) $font "sans")
       '((mequal simp) $font_size 15)
       '((mequal simp) $file_name "@FILESDIR@/maxout")))
  ;; wxMaxima's inline-plot commands (common in .wxm files): plots are
  ;; always shown in the worksheet here.
  (moa-try
    (dolist (def '("wxplot2d([a]):=apply(plot2d,a)"
                   "wxplot3d([a]):=apply(plot3d,a)"
                   "wxdraw([a]):=apply(draw,a)"
                   "wxdraw2d([a]):=apply(draw2d,a)"
                   "wxdraw3d([a]):=apply(draw3d,a)"
                   "wximplicit_plot([a]):=apply(implicit_plot,a)"
                   "wxcontour_plot([a]):=apply(contour_plot,a)"))
      (meval ($parse_string def))))
)

;;; plot2d, plot3d, contour_plot, ... return the names of the files they
;;; wrote. For a plot shown in the worksheet that is noise (and the SVG file
;;; has already been moved), so they return done instead. If no plot was
;;; made (e.g. gnuplot failed), the result is left as it is.
(defun moa-worksheet-plot-p (r)
  (and (consp r) (eq (caar r) 'mlist)
       (some #'(lambda (x)
                 (and (stringp x)
                      (search "maxout.svg" x :start2 (max 0 (- (length x) 10)))))
             (cdr r))))
(moa-try
  (dolist (f '($plot2d $plot3d))
    (let ((orig (symbol-function f)))
      (setf (symbol-function f)
            #'(lambda (&rest args)
                (let* ((before *moa-plot-count*)
                       (r (apply orig args)))
                  (if (and (moa-worksheet-plot-p r) (> *moa-plot-count* before))
                      '$done
                      r)))))))

;;; Optional user start-up file: @FILESDIR@/maxima-init.mac
(if (probe-file "@FILESDIR@/maxima-init.mac")
    (moa-try ($load "@FILESDIR@/maxima-init.mac")))
