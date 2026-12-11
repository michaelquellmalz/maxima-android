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

;;; A shorter start-up message than Maxima's five lines, for small screens
;;; (the app shows it in small print). It keeps what Maxima's says about
;;; its licence, adds that there is no warranty and where to read the
;;; licences (the About page), and keeps the dedication.
(defun maxima::maxima-banner ()
  (format t "~&Maxima ~A, ECL ~A~%" maxima::*autoconf-version* (lisp-implementation-version))
  (format t "Free software under the GNU GPL, with no warranty: see About.~%")
  (format t "Dedicated to the memory of William Schelter.~%"))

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
;;; While the frames of an animation are made (moa-animate), their files are
;;; collected here instead of being announced one by one.
(defvar *moa-collected-plots* nil)
(defun moa-take-plot (&optional args)
  (let ((f (probe-file *moa-plot-file*)))
    (when f
      (let ((dest (format nil "@FILESDIR@/plots/plot-~D-~D.svg"
                          (si:getpid) (incf *moa-plot-count*))))
        (ensure-directories-exist dest)
        (rename-file f dest)
        (unless *moa-collected-plots*
          (moa-try (moa-keep-script args dest)))
        (if *moa-collected-plots*
            (push dest (car *moa-collected-plots*))
            (progn
              (format t "~C~A~C" (code-char 6) dest (code-char 3))
              (finish-output)))))))

;;; 3D plots can be turned in the plot viewer, which runs gnuplot again on
;;; the plot's script with another view (PlotTurner.java). The script of a
;;; 3D plot (splot; not a map, not several plots in one) is kept next to
;;; the plot as <plot>.gnuplot, and draw3d's data file, which the next
;;; draw overwrites, as <plot>.data. args: those of $system; the last
;;; names the script, quoted (gnuplot_file_args or gnuplot_view_args, e.g.
;;; -persist "/.../x.gnuplot").
(defvar *moa-max-script* (* 16 1024 1024))

(defun moa-read-file (path)
  (with-open-file (in path)
    (let* ((s (make-string (file-length in)))
           (n (read-sequence s in)))
      (subseq s 0 n))))

(defun moa-write-file (path text)
  (with-open-file (out path :direction :output :if-exists :supersede)
    (write-string text out)))

(defun moa-replace-all (s old new)
  (with-output-to-string (out)
    (let ((start 0))
      (loop for i = (search old s :start2 start)
            while i do
              (write-string s out :start start :end i)
              (write-string new out)
              (setq start (+ i (length old))))
      (write-string s out :start start))))

(defun moa-gnuplot-file-p (path)
  (and (> (length path) 8)
       (string= ".gnuplot" path :start2 (- (length path) 8))))

;;; draw writes its data to a file named in the script in single quotes
;;; (each quote is tried as an opening one: titles may contain quotes).
(defun moa-script-data-file (text script)
  (loop with i = 0
        for open = (position #\' text :start i)
        for close = (and open (position #\' text :start (1+ open)))
        while close do
          (let ((name (subseq text (1+ open) close)))
            (when (and (moa-gnuplot-file-p name) (string/= name script)
                       (probe-file name))
              (return name)))
          (setq i (1+ open))))

(defun moa-line-p (text line)
  "Whether a line of text begins with line."
  (or (eql 0 (search line text))
      (search (format nil "~%~A" line) text)))

(defun moa-script-arg (args)
  (let ((arg (car (last args))))
    (when (stringp arg)
      (let* ((close (position #\" arg :from-end t))
             (open (and close (position #\" arg :end close :from-end t))))
        (if open (subseq arg (1+ open) close) (string-trim " " arg))))))

(defun moa-keep-script (args dest)
  (let ((script (moa-script-arg args)))
    (when (and script (moa-gnuplot-file-p script) (probe-file script))
      (let ((text (with-open-file (in script)
                    (and (<= (file-length in) *moa-max-script*)
                         (moa-read-file script)))))
        (when (and text (moa-line-p text "splot")
                   (not (search "set view map" text))
                   (not (moa-line-p text "set multiplot")))
          (let ((data (moa-script-data-file text script)))
            (when data
              (let ((copy (concatenate 'string dest ".data")))
                (moa-write-file copy (moa-read-file data))
                (setq text (moa-replace-all text data copy)))))
          (moa-write-file (concatenate 'string dest ".gnuplot") text))))))

;;; Android has no /bin/sh. Maxima runs gnuplot (and system()) through a
;;; shell, so use Android's.
(defun $system (&rest args)
  (let ((cmd (format nil "~{~a~^ ~}" args)))
    (multiple-value-bind (stream code)
        (ext:run-program "/system/bin/sh" (list "-c" cmd)
                         :input nil :output *standard-output* :wait t)
      (declare (ignore stream))
      (moa-try (moa-take-plot args))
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

;;; Functions of share packages that Maxima does not load by itself, such as
;;; simplify_sum: before a command that calls one runs, the app asks whether
;;; to load its package. package-index.txt (written by
;;; engine/make-package-index.sh, copied here by the app) lists them:
;;; Lisp symbol name TAB package. The question is U+0007 name U+001F
;;; package U+0003; the app answers by creating the file moa-load-answer
;;; with y or n (not on standard input, which may already hold the next
;;; commands).
(defvar *moa-package-index* nil)
(defvar *moa-load-declined* nil)   ; functions whose package was not wanted
(defvar *moa-load-answer* "@FILESDIR@/moa-load-answer")

(defun moa-package-index ()
  (or *moa-package-index*
      (let ((h (make-hash-table :test #'eq)))
        (moa-try
          (with-open-file (in "@FILESDIR@/package-index.txt")
            (loop for line = (read-line in nil) while line do
              (let ((tab (position #\Tab line)))
                (when tab
                  (setf (gethash (intern (subseq line 0 tab) :maxima) h)
                        (subseq line (1+ tab))))))))
        (setq *moa-package-index* h))))

;;; A function Maxima knows (the same test as engine/make-package-index.sh).
(defun moa-defined-p (s)
  (or (fboundp s) (mfboundp s) (get s 'autoload) (get s 'operators)
      (get s 'mfexpr*) (get s 'alias)))

;;; (function . package) for each function of a package not loaded that
;;; the input calls. Nothing if the input loads a package itself; the
;;; function being defined (f(x) := ...) and quoted calls do not count.
(defun moa-missing-packages (form)
  (let ((index (moa-package-index)) (found nil))
    (labels ((walk (x)
               (when (and (consp x) (consp (car x)))
                 (let ((op (caar x)) (args (cdr x)))
                   (when (eq op '$load) (return-from moa-missing-packages nil))
                   (when (member op '(mdefine mdefmacro)) (setq args (cdr args)))
                   (unless (eq op 'mquote)
                     (let ((pkg (and (symbolp op) (gethash op index))))
                       (when (and pkg (not (moa-defined-p op))
                                  (not (member op *moa-load-declined*))
                                  (not (rassoc pkg found :test #'equal)))
                         (push (cons op pkg) found)))
                     (when (listp (cdr (last args))) ; not a dotted list
                       (mapc #'walk args)))))))
      (walk form))
    (nreverse found)))

(defun moa-ask-load (name pkg)
  (ignore-errors (delete-file *moa-load-answer*))
  (format t "~C~A~C~A~C" (code-char 7) (moa-strip-controls ($sconcat name))
          (code-char 31) pkg (code-char 3))
  (finish-output)
  (loop
    (let ((a (ignore-errors
              (with-open-file (in *moa-load-answer*) (read-line in nil "")))))
      (when a
        (ignore-errors (delete-file *moa-load-answer*))
        (return (string= (string-trim " " a) "y"))))
    (sleep 0.1)))

(defun moa-offer-packages (form)
  (dolist (f (ignore-errors (moa-missing-packages form)))
    (unless (moa-defined-p (car f))   ; an earlier package may have defined it
      (if (moa-ask-load (car f) (cdr f))
          (let (($loadprint nil))
            (declare (special $loadprint))
            ($load (cdr f)))
          (push (car f) *moa-load-declined*)))))

(let ((eval (symbol-function 'toplevel-macsyma-eval)))
  (setf (symbol-function 'toplevel-macsyma-eval)
        #'(lambda (x)
            (moa-offer-packages x)
            (funcall eval x))))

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

;;; Matrices: Maxima writes \ifx\endpmatrix\undefined\pmatrix{...}\else
;;; \begin{pmatrix}...\fi, to suit both plain TeX and LaTeX; MathJax has no
;;; \ifx and showed a bar instead. Plain LaTeX rows instead.
(defun tex-matrix (x l r)
  (let ((rows (mapcar #'(lambda (y) (tex-list (cdr y) nil nil "&")) (cdr x))))
    (append l '("\\begin{pmatrix}")
            (and rows (reduce #'(lambda (a b) (append a '("\\\\ ") b)) rows))
            '("\\end{pmatrix}") r)))

;;; Negative fractions: unary minus binds tighter than a quotient, so
;;; Maxima wrote -1/2 as -(1/2). A TeX fraction needs no parentheses there.
;;; (Only unary minus binds between 122 and 135.)
(defprop mquotient 135 tex-lbp)
(defprop rat 135 tex-lbp)

;;; Neither does a product: -(sqrt(3)*%i) as Maxima's 2D display shows it.
;;; The product's first factor is still bracketed if it is a sum.
(defprop moa-minus-product 110 tex-rbp)
(defun moa-tex-mminus (x l r)
  (if (and (consp (cadr x)) (consp (car (cadr x))) (eq (caar (cadr x)) 'mtimes))
      (tex (cadr x) (append l '("-")) r 'moa-minus-product rop)
      (tex-prefix x l r)))
(defprop mminus moa-tex-mminus tex)

;;; mod(a, b): Maxima writes a \rm{mod} b, which TeX shows as "amodb".
(defprop $mod ("\\bmod ") texsym)

;;; Bigfloats: Maxima writes 3.14b0 as 3.14_B \times 10^{0}; leave out the
;;; power of ten when it is 0. Long numbers may break onto the next line
;;; (MathJax does not break a line inside a number by itself).
(defun moa-breakable-digits (s)
  (if (< (length s) 40)
      s
      (with-output-to-string (out)
        (loop for i from 0 below (length s) by 10
              do (when (plusp i) (write-string "\\allowbreak " out))
                 (write-string s out :start i :end (min (length s) (+ i 10)))))))

(defvar *moa-texnumformat* (symbol-function 'texnumformat))
(defun texnumformat (atom)
  (let ((s (funcall *moa-texnumformat* atom)))
    (if (integerp atom) (moa-breakable-digits s) s)))

(defun tex-bigfloat (x l r)
  (let* ((s (format nil "~{~A~}" (fpformat x)))
         (b (position-if #'(lambda (c) (char-equal c #\b)) s)))
    (if (null b)
        (append l (list s) r)
        (let ((mant (moa-breakable-digits (subseq s 0 b)))
              (expo (subseq s (1+ b))))
          (append l (list (if (string= expo "0")
                              (concatenate 'string mant "_B")
                              (concatenate 'string mant "_B \\times 10^{" expo "}")))
                  r)))))

;;; Operators defined with infix, nary, prefix, postfix and matchfix:
;;; Maxima's TeX writes a << b as <<(a, b). Use the operator notation, as
;;; the 2D display does. texput(op, ...) still has the last word.
(defun moa-tex-opname (chars)
  (let ((s (string-trim " " (coerce chars 'string))))
    (if (every #'alphanumericp s)
        (concatenate 'string "\\mathrm{" s "}")
        ;; each character in braces: no relation spacing inside <| or <<
        (with-output-to-string (out)
          (loop for c across s do
            (write-char #\{ out)
            (case c
              ((#\{ #\} #\$ #\% #\& #\# #\_) (write-char #\\ out) (write-char c out))
              (#\\ (write-string "\\backslash " out))
              (#\^ (write-string "\\hat{}" out))
              (#\~ (write-string "\\sim " out))
              (t (write-char c out)))
            (write-char #\} out))))))

(defvar *moa-tex-function* (symbol-function 'tex-function))
(defun tex-function (x l r op)
  (let* ((f (caar x))
         (n (length (cdr x)))
         (dim (and (symbolp f)
                   (or (get f 'moa-opsym) (not (get f 'texsym)))
                   (get f 'dimension)))
         (d (and dim (get f 'dissym)))
         (fn (case dim
               (dimension-infix (and (= n 2) 'tex-infix))
               (dimension-nary (and (>= n 2) 'tex-nary))
               (dimension-prefix (and (= n 1) 'tex-prefix))
               (dimension-postfix (and (= n 1) 'tex-postfix))
               (dimension-match 'tex-matchfix))))
    (if (and fn d)
        (progn
          (setf (get f 'moa-opsym) t)
          (setf (get f 'texsym)
                (if (eq dim 'dimension-match)
                    ;; as Maxima's own: ((left) right)
                    (list (list (concatenate 'string "\\mathopen{" (moa-tex-opname (car d)) "} "))
                          (concatenate 'string " \\mathclose{" (moa-tex-opname (cdr d)) "}"))
                    (list (case dim
                            ((dimension-infix dimension-nary)
                             (concatenate 'string " \\mathbin{" (moa-tex-opname d) "} "))
                            (t (concatenate 'string "{" (moa-tex-opname d) "} "))))))
          (funcall fn x l r))
        (funcall *moa-tex-function* x l r op))))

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

;;; A monomial such as 6 a^2 c^2 is kept on one line: in braces, which
;;; MathJax does not break inside (it would break at the thin spaces).
(defun moa-simple-factor-p (e)
  (or (atom e)
      (and (consp (car e)) (member (caar e) '(mexpt rat bigfloat))
           (every #'atom (cdr e)))))

(defun moa-tex-mtimes (x l r)
  (let ((y (cdr x)) (ext-lop lop) (ext-rop rop) (op (caar x)))
    (when (and (cdr y) (every #'moa-simple-factor-p y))
      (setq l (append l (list "{")) r (cons "}" r)))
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

;;; Subscripts as in wxMaxima (wxsubscripts). Maxima itself writes x_1 and
;;; x1 as x with subscript 1. With wxsubscripts true (the default) also a
;;; letter or Greek letter followed by _ and letters or digits gets a
;;; subscript: x_a, v_max, alpha_i, T_0. With wxsubscripts all every name
;;; with an underscore does (the part after the first _), with false only
;;; Maxima's own. wxdeclare_subscripted(name) makes one name subscripted
;;; whatever wxsubscripts says, wxdeclare_subscripted(name, false) never.
(defmvar $wxsubscripts t)
(defmfun $wxdeclare_subscripted (name &optional (on t))
  (setf (get name 'moa-subscripted) (if on t '$no))
  '$done)

(defun moa-texword (part)
  ;; \alpha for "alpha": the TeX word Maxima has for a name, if any
  (let ((s (find-symbol (maybe-invert-string-case (concatenate 'string "$" part))
                        :maxima)))
    (and s (get s 'texword))))

(defun moa-tex-name-part (part)
  ;; a Greek letter, a letter, digits, or a longer name in italics
  (cond ((moa-texword part))
        ((or (= (length part) 1) (every #'digit-char-p part)) part)
        (t (concatenate 'string "{\\it " (quote-chars part "_") "}"))))

(defun moa-tex-subscripted (sym)
  (let* ((decl (get sym 'moa-subscripted))
         (mode (cond ((eq decl t) '$all) ((eq decl '$no) nil) (t $wxsubscripts)))
         (name ($sconcat sym))
         (pos (and mode (position #\_ name))))
    (when (and pos (plusp pos) (< pos (1- (length name))))
      (let ((base (subseq name 0 pos)) (sub (subseq name (1+ pos))))
        (when (or (eq mode '$all)
                  (and (eq mode t)
                       (every #'alphanumericp sub)
                       (not (every #'digit-char-p sub)) ; Maxima does those
                       (every #'alpha-char-p base)
                       (or (= (length base) 1) (moa-texword base))))
          (concatenate 'string "{" (moa-tex-name-part base) "}_{"
                       (moa-tex-name-part sub) "}"))))))

(defvar *moa-tex-stripdollar* (symbol-function 'tex-stripdollar))
(defun tex-stripdollar (sym)
  (or (ignore-errors (moa-tex-subscripted sym))
      (funcall *moa-tex-stripdollar* sym)))

;;; One-line input form of an expression, used for "copy as input".
(defun moa-input-form (expr)
  (let (($stringdisp t))
    (declare (special $stringdisp))
    (coerce (mstring expr) 'string)))

(defun moa-strip-controls (s)
  ;; the protocol characters must not appear inside a field
  (substitute-if #\space
                 #'(lambda (c) (member (char-code c) '(2 3 4 5 6 7 14 30 31)))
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

;;; always save support (Session menu): variables, functions, macros,
;;; arrays, changed options and the numbered results, for Open > Saved session
(defvar *save_file* "@FILESDIR@/saveddata")
(defun $ssave ()
  (meval `(($save) ,*save_file* $values $functions $macros $arrays $myoptions $labels
           ((mequal) $linenum $linenum)))
  t)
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
;;; (gnuplot loads libgnuplot-preload.so first, which replaces setuid and
;;; tmpfile: they do not work in an app; see engine/gnuplot-preload.c.)
(moa-try
  (let ((gp (si:getenv "MOA_GNUPLOT")))
    (when gp (setq $gnuplot_command gp)))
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
                   "wxcontour_plot(e,[a]):=apply(plot2d,cons([contour,e],a))"))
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

;;; Animations with a slider, as in wxMaxima:
;;;   with_slider(a, values, plot2d arguments...)       (also wxanimate)
;;;   with_slider_draw(a, values, draw2d arguments...)  (also wxanimate_draw)
;;;   with_slider_draw3d(a, values, draw3d arguments...)(also wxanimate_draw3d)
;;; make one plot for each value of a and show them in the worksheet as one
;;; picture with a slider and a play button (wxanimate_framerate pictures a
;;; second). Sent to the app as U+000E variable U+001F frame rate, then
;;; U+001F value U+001F file for each picture, and U+0003.
(defmvar $wxanimate_framerate 2)
(defvar *moa-max-frames* 100)

(defun moa-animate (plotter name args)
  (unless (>= (length args) 3)
    (merror "~M: expected a variable, a list of values and the arguments of ~M."
            name plotter))
  (let ((var (car args))
        (vals (meval (cadr args)))
        (frames nil))
    (unless (symbolp var)
      (merror "~M: the first argument must be a variable; found: ~M" name var))
    (unless ($listp vals)
      (merror "~M: the second argument must be a list of values; found: ~M" name vals))
    (when (> (length (cdr vals)) *moa-max-frames*)
      (merror "~M: at most ~M pictures; found: ~M" name *moa-max-frames* (length (cdr vals))))
    (let ((*moa-collected-plots* (list nil)))
      (dolist (v (cdr vals))
        (let ((before (car *moa-collected-plots*)))
          ;; block([var: v], plotter(args...))
          (meval `((mprog) ((mlist) ((msetq) ,var ((mquote) ,v)))
                   ((,plotter) ,@(cddr args))))
          (unless (eq before (car *moa-collected-plots*))
            (push (cons v (car (car *moa-collected-plots*))) frames)))))
    (when frames
      (format t "~C~A~C~A" (code-char 14) (moa-strip-controls ($sconcat var))
              (code-char 31)
              (let ((r $wxanimate_framerate))
                (if (and (realp r) (plusp r)) (float r) 2.0)))
      (dolist (f (reverse frames))
        (format t "~C~A~C~A" (code-char 31)
                (moa-strip-controls (handler-case (moa-input-form (car f)) (error () "")))
                (code-char 31) (cdr f)))
      (format t "~C" (code-char 3))
      (finish-output))
    '$done))

(defmspec $with_slider (l) (moa-animate '$plot2d '$with_slider (cdr l)))
(defmspec $wxanimate (l) (moa-animate '$plot2d '$wxanimate (cdr l)))
(defmspec $with_slider_draw (l) (moa-animate '$draw2d '$with_slider_draw (cdr l)))
(defmspec $wxanimate_draw (l) (moa-animate '$draw2d '$wxanimate_draw (cdr l)))
(defmspec $with_slider_draw3d (l) (moa-animate '$draw3d '$with_slider_draw3d (cdr l)))
(defmspec $wxanimate_draw3d (l) (moa-animate '$draw3d '$wxanimate_draw3d (cdr l)))

;;; wxMaxima's table_form(data): a matrix, a list of lists (the rows) or a
;;; list (one column) shown as a table with rules. Shown like disp() shows
;;; an expression (without a label); returns done. Further arguments
;;; (wxMaxima's options) are accepted and ignored.
(defun moa-tex-cell (x)
  (handler-case ($tex1 x)
    (error () (moa-tex-text (moa-input-form x)))))

(defmfun $table_form (data &rest options)
  (declare (ignore options))
  (let ((rows (cond (($matrixp data) (mapcar #'cdr (cdr data)))
                    ((and ($listp data) (cdr data) (every #'$listp (cdr data)))
                     (mapcar #'cdr (cdr data)))
                    (($listp data) (mapcar #'list (cdr data)))
                    (t (merror "table_form: expected a matrix or a list; found: ~M" data)))))
    (let* ((ncol (reduce #'max rows :key #'length :initial-value 1))
           (tex (with-output-to-string (s)
                  (format s "\\begin{array}{|~{~A~}}\\hline " (loop repeat ncol collect "c|"))
                  (dolist (r rows)
                    (format s "~{~A~^ & ~} \\\\ \\hline " (mapcar #'moa-tex-cell r)))
                  (format s "\\end{array}"))))
      (format t "~C~C~A~C~A~C" (code-char 2) (code-char 31) (moa-strip-controls tex)
              (code-char 31)
              (moa-strip-controls (handler-case (moa-input-form data) (error () "")))
              (code-char 3))
      (finish-output)
      '$done)))

;;; Optional user start-up file: @FILESDIR@/maxima-init.mac
(if (probe-file "@FILESDIR@/maxima-init.mac")
    (moa-try ($load "@FILESDIR@/maxima-init.mac")))
